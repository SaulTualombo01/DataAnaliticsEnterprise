from pathlib import Path
import json
import base64
import os
import re
import secrets
import sys
import socket
import subprocess
import time
import tempfile
import shutil
import urllib.error
import urllib.request
import xml.etree.ElementTree as ET

repo = Path(__file__).resolve().parent.parent
artifacts = os.environ.get('TIC_TEST_ARTIFACTS')
if artifacts: Path(artifacts).mkdir(parents=True, exist_ok=True)
work = Path(tempfile.mkdtemp(prefix='tic-postgres-it-', dir=artifacts))
pg = Path(os.environ.get('PG_BIN', r'C:\Program Files\PostgreSQL\18\bin'))
cluster = work / ('postgres-test-' + secrets.token_hex(4))
password_file = work / 'temporary-password.txt'
admin_password = secrets.token_urlsafe(32)
app_password = secrets.token_urlsafe(32)
password_file.write_text(admin_password, encoding='utf-8')
env = dict(os.environ); env['TIC_READS_ENABLED']='true'
env['PGPASSWORD'] = admin_password
env['JAVA_HOME'] = os.environ.get('JAVA_HOME', r'C:\Program Files\Java\jdk-24')
env['BOOTSTRAP_ADMIN_ENABLED'] = 'false'
csv_files = work / 'csv-files'
csv_files.mkdir()
env['TIC_CATALOGO_CSV_DIRECTORY'] = str(csv_files.resolve())
env.update(TIC_READS_MAX_ROWS='10000',TIC_READS_MAX_BYTES='10485760',TIC_READS_MAX_TIMEOUT_MS='60000',TIC_READS_MAX_RECEIPTS_PER_PROJECT='1000',TIC_READS_MAX_CONCURRENT='2')
env.update(TIC_SECRETS_KEY_IDS='m1_test', TIC_SECRETS_ACTIVE_KEY_ID='m1_test', TIC_SECRETS_ALLOW_LOCAL_INSECURE='true', TIC_SECRETS_KEY_M1_TEST=base64.b64encode(secrets.token_bytes(32)).decode('ascii'))
env['PATH'] = env['JAVA_HOME'] + r'\bin;' + env['PATH']
with socket.socket() as socket_:
    socket_.bind(('127.0.0.1', 0))
    port = socket_.getsockname()[1]

def run(args, **kwargs):
    # pg_ctl en Windows puede heredar handles de las pipes hacia el servidor.
    # Usar archivo evita que communicate espere a que termine el servidor.
    log = work / 'cluster-command.log'
    with log.open('w', encoding='utf-8') as output:
        result = subprocess.run([str(a) for a in args], env=env, text=True,
                                stdout=output, stderr=subprocess.STDOUT, **kwargs)
    if result.returncode:
        raise RuntimeError(log.read_text(encoding='utf-8', errors='replace'))
    return result

started = False
unreachable = None
try:
    run([pg/'initdb.exe', '-D', cluster, '-U', 'tic_test_admin', '--auth=scram-sha-256',
         '--pwfile', password_file, '--encoding=UTF8', '--locale=C'], timeout=60)
    password_file.unlink()
    run([pg/'pg_ctl.exe', '-D', cluster, '-l', cluster/'server.log', '-o', f'-h 127.0.0.1 -p {port} -c max_connections=300', '-w', 'start'], timeout=60)
    started = True
    run([pg/'psql.exe','-h','127.0.0.1','-p',str(port),'-U','tic_test_admin','-d','postgres','-v','ON_ERROR_STOP=1'],
        input=f"CREATE ROLE tic_test_app LOGIN NOSUPERUSER PASSWORD '{app_password}';\nCREATE DATABASE tic_model_test OWNER tic_test_app;\nCREATE DATABASE tic_upgrade_test OWNER tic_test_app;\n", timeout=20)
    run([pg/'psql.exe','-h','127.0.0.1','-p',str(port),'-U','tic_test_admin','-d','postgres','-v','ON_ERROR_STOP=1'],
        input=''.join(f"CREATE DATABASE tic_reconcile_{i} OWNER tic_test_app;\n" for i in range(1,12)),timeout=20)
    env['DB_RECONCILE_BASE']=f'jdbc:postgresql://127.0.0.1:{port}/tic_reconcile_'
    tc11_password=secrets.token_urlsafe(32)
    run([pg/'psql.exe','-h','127.0.0.1','-p',str(port),'-U','tic_test_admin','-d','postgres','-v','ON_ERROR_STOP=1'],
        input=f"CREATE ROLE tic_tc11_source LOGIN NOSUPERUSER PASSWORD '{tc11_password}';\nCREATE DATABASE tic_tc11_source OWNER tic_tc11_source;\n",timeout=20)
    env.update(TC11_SOURCE_URL=f'jdbc:postgresql://127.0.0.1:{port}/tic_tc11_source',TC11_SOURCE_USER='tic_tc11_source',TC11_SOURCE_PASSWORD=tc11_password)
    reader_password = secrets.token_urlsafe(32)
    run([pg/'psql.exe','-h','127.0.0.1','-p',str(port),'-U','tic_test_admin','-d','postgres','-v','ON_ERROR_STOP=1'],
        input=f"CREATE ROLE tic_origin_reader LOGIN NOSUPERUSER PASSWORD '{reader_password}';\nCREATE DATABASE tic_source_test OWNER tic_test_admin;\n", timeout=20)
    fixture = repo/'DataAnaliticsEnterprise/Backend/src/test/resources/postgres/origen_m103.sql'
    run([pg/'psql.exe','-h','127.0.0.1','-p',str(port),'-U','tic_test_admin','-d','tic_source_test','-v','ON_ERROR_STOP=1'],
        input=fixture.read_text(encoding='utf-8'), timeout=20)
    for ref in ('FIXTURE','FIXTURE_BAD'):
        prefix='TIC_SOURCE_'+ref+'_'
        env.update({prefix+'HOST':'127.0.0.1', prefix+'PORT':str(port), prefix+'DATABASE':'tic_source_test',
                    prefix+'USER':'tic_origin_reader', prefix+'PASSWORD':reader_password if ref=='FIXTURE' else secrets.token_urlsafe(32),
                    prefix+'SSLMODE':'disable'})
    unreachable=socket.socket();unreachable.bind(('127.0.0.1',0))
    unreachable_port=unreachable.getsockname()[1]
    env['TIC_SOURCE_UNREACHABLE_PORT']=str(unreachable_port)
    env['TIC_CATALOGO_POSTGRES_MAX_CONNECTIONS']='4'
    env['TIC_CATALOGO_POSTGRES_ALLOWED_TARGETS']=json.dumps([
        {'host':'127.0.0.1','port':port,'database':'tic_source_test','sslmode':'disable'},
        {'host':'127.0.0.1','port':port,'database':'tic_source_test','sslmode':'verify-full'},
        {'host':'127.0.0.1','port':unreachable_port,'database':'tic_source_test','sslmode':'disable'}])
    env['DB_URL'] = f'jdbc:postgresql://127.0.0.1:{port}/tic_model_test'
    env['DB_UPGRADE_URL'] = f'jdbc:postgresql://127.0.0.1:{port}/tic_upgrade_test'
    env['DB_USER'] = 'tic_test_app'
    env['DB_PASSWORD'] = app_password
    maven = os.environ.get('MAVEN_CMD') or shutil.which('mvn.cmd') or shutil.which('mvn') or r'C:\Program Files\Apache Software Foundation\apache-maven-3.9.10\bin\mvn.cmd'
    print(f'PostgreSQL temporal aislado iniciado en puerto {port}.', flush=True)
    build_root = repo / 'DataAnaliticsEnterprise'
    assert (build_root/'target').resolve().parent == build_root.resolve()
    pom = ET.parse(build_root/'pom.xml')
    assert pom.find('.//{http://maven.apache.org/POM/4.0.0}build/{http://maven.apache.org/POM/4.0.0}directory') is None
    result = subprocess.run([maven,'-B','-ntp','-f','DataAnaliticsEnterprise/pom.xml','-Ppostgres-it','clean','verify'], cwd=repo, env=env)
    if result.returncode:
        raise RuntimeError(f'Maven falló con código {result.returncode}')

    log_file = work / 'packaged-startup.log'
    with log_file.open('w', encoding='utf-8') as output:
        process = subprocess.Popen([env['JAVA_HOME']+r'\bin\java.exe','-jar',
            str(repo/'DataAnaliticsEnterprise/target/DataAnaliticsEnterprise-1.0-SNAPSHOT.jar'),
            '--server.address=127.0.0.1','--server.port=0'], cwd=repo, env=env,
            stdout=output, stderr=subprocess.STDOUT, creationflags=subprocess.CREATE_NO_WINDOW)
        try:
            deadline = time.monotonic() + 40
            while time.monotonic() < deadline:
                log = log_file.read_text(encoding='utf-8', errors='replace')
                match = re.search(r'Tomcat started on port (\d+)', log)
                if match and 'Started DataAnaliticsEnterprise in' in log:
                    break
                if process.poll() is not None:
                    raise RuntimeError(log)
                time.sleep(0.25)
            else:
                raise TimeoutError(log)
            try:
                with urllib.request.urlopen(f'http://127.0.0.1:{match.group(1)}/', timeout=5) as response:
                    status = response.status
            except urllib.error.HTTPError as error:
                status = error.code
            expected_status = 401
            assert status == expected_status, status
            print('JAR ejecutable: migraciones validadas y servidor HTTP comprobado.', flush=True)
        finally:
            process.terminate()
            process.wait(timeout=15)
    summary = {'postgres_version': '18.4', 'isolated_cluster': str(cluster), 'maven_profile': 'postgres-it',
               'maven_verify': 'PASS', 'jar_http_status': status, 'jar_startup': 'PASS', 'source_fixture': 'separate database, REFERENCES only'}
    suites=[ET.parse(p).getroot() for p in (build_root/'target/surefire-reports').glob('TEST-*.xml')]
    summary.update(tests=sum(int(s.attrib['tests']) for s in suites),failures=sum(int(s.attrib['failures']) for s in suites),
                   errors=sum(int(s.attrib['errors']) for s in suites),skipped=sum(int(s.attrib['skipped']) for s in suites))
    (work/'verification.json').write_text(json.dumps(summary, indent=2), encoding='utf-8')
    print(f'EVIDENCIA: {work}', flush=True)
finally:
    if unreachable is not None: unreachable.close()
    if password_file.exists():
        password_file.unlink()
    if started:
        run([pg/'pg_ctl.exe','-D',cluster,'-m','fast','-w','stop'], timeout=30)
        print('PostgreSQL temporal detenido. No se modificó la instancia existente.', flush=True)

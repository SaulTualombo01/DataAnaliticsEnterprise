param([switch]$SoloM2, [switch]$Navegador)
$ErrorActionPreference = 'Stop'
$repoRoot = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..'))
$container = 'tic-m2-test-' + [Guid]::NewGuid().ToString('N').Substring(0, 12)
$adminPassword = [Guid]::NewGuid().ToString('N') + [Guid]::NewGuid().ToString('N')
$appPassword = [Guid]::NewGuid().ToString('N') + [Guid]::NewGuid().ToString('N')
$sourcePassword = [Guid]::NewGuid().ToString('N') + [Guid]::NewGuid().ToString('N')
$readerPassword = [Guid]::NewGuid().ToString('N') + [Guid]::NewGuid().ToString('N')
$mysqlContainer = 'tic-m1-mysql-' + [Guid]::NewGuid().ToString('N').Substring(0, 12)
$mysqlRootPassword = [Guid]::NewGuid().ToString('N')
$mysqlReaderPassword = [Guid]::NewGuid().ToString('N')
$mysqlCreated = $false
$names = @('POSTGRES_PASSWORD','DB_URL','DB_USER','DB_PASSWORD','DB_UPGRADE_URL','DB_RECONCILE_BASE',
    'TC11_SOURCE_URL','TC11_SOURCE_USER','TC11_SOURCE_PASSWORD','BOOTSTRAP_ADMIN_ENABLED',
    'TIC_SECRETS_KEY_IDS','TIC_SECRETS_ACTIVE_KEY_ID','TIC_SECRETS_ALLOW_LOCAL_INSECURE','M2_WORKER_ENABLED',
    'M2_CSV_KEY','M2_CSV_KEYS','M2_CSV_ACTIVE_KEY','QUALITY_E2E_EMAIL','QUALITY_E2E_PASSWORD','QUALITY_E2E_LEGACY_EMAIL','API_PROXY_TARGET','SWAGGER_ENABLED',
    'TIC_READS_ENABLED','TIC_READS_MAX_ROWS','TIC_READS_MAX_BYTES','TIC_READS_MAX_TIMEOUT_MS','TIC_READS_MAX_RECEIPTS_PER_PROJECT',
    'TIC_READS_MAX_CONCURRENT','TIC_SECRETS_KEY_M1_TEST','TIC_CATALOGO_CSV_DIRECTORY','TIC_SOURCE_UNREACHABLE_PORT',
    'TIC_CATALOGO_POSTGRES_MAX_CONNECTIONS','TIC_CATALOGO_POSTGRES_ALLOWED_TARGETS','MYSQL_ROOT_PASSWORD',
    'TIC_MYSQL_HOST','TIC_MYSQL_PORT','TIC_MYSQL_DATABASE','TIC_MYSQL_USER','TIC_MYSQL_PASSWORD','TIC_CATALOGO_MYSQL_ALLOWED_TARGETS')
$sourceNames = foreach ($ref in 'FIXTURE','FIXTURE_BAD') { foreach ($part in 'HOST','PORT','DATABASE','USER','PASSWORD','SSLMODE') { "TIC_SOURCE_${ref}_$part" } }
$names += $sourceNames
$previous = @{}
foreach ($name in $names) { $previous[$name] = [Environment]::GetEnvironmentVariable($name,'Process') }
$created = $false
$backendProcess = $null
$unreachable = $null
$csvDirectory = Join-Path ([IO.Path]::GetTempPath()) ('tic-csv-' + [Guid]::NewGuid().ToString('N'))
Push-Location -LiteralPath $repoRoot
try {
    $env:POSTGRES_PASSWORD = $adminPassword
    & docker run --detach --name $container --label 'tic.purpose=m2-verification' --publish '127.0.0.1::5432' --env POSTGRES_PASSWORD postgres:18-alpine -c max_connections=300 | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'Inicia Docker Desktop y vuelve a ejecutar la prueba.' }
    $created = $true
    $env:POSTGRES_PASSWORD = $null
    $ready = $false
    for ($attempt = 0; $attempt -lt 40; $attempt++) {
        & docker exec $container pg_isready -U postgres -d postgres 2>$null | Out-Null
        if ($LASTEXITCODE -eq 0) { $ready = $true; break }
        Start-Sleep -Milliseconds 500
    }
    if (-not $ready) { throw 'La base temporal no estuvo disponible a tiempo.' }
    $mapping = & docker port $container 5432/tcp
    if ($mapping -notmatch '^127\.0\.0\.1:(\d+)$') { throw 'El puerto temporal debe estar limitado a loopback.' }
    $port = $Matches[1]
    $sql = "CREATE ROLE tic_test_app LOGIN NOSUPERUSER PASSWORD '$appPassword';`nCREATE DATABASE tic_tc_test OWNER tic_test_app;`nCREATE DATABASE tic_upgrade_test OWNER tic_test_app;`nCREATE ROLE tic_tc11_source LOGIN NOSUPERUSER PASSWORD '$sourcePassword';`nCREATE DATABASE tic_tc11_source OWNER tic_tc11_source;`nCREATE ROLE tic_origin_reader LOGIN NOSUPERUSER PASSWORD '$readerPassword';`nCREATE DATABASE tic_source_test;`n"
    foreach ($number in 1..11) { $sql += "CREATE DATABASE tic_reconcile_$number OWNER tic_test_app;`n" }
    $sql | & docker exec -i $container psql -U postgres -d postgres -v ON_ERROR_STOP=1 | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'No se pudo preparar el rol y las bases temporales.' }
    Get-Content -Raw -LiteralPath (Join-Path $repoRoot 'DataAnaliticsEnterprise/Backend/src/test/resources/postgres/origen_m103.sql') |
        & docker exec -i $container psql -U postgres -d tic_source_test -v ON_ERROR_STOP=1 | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'No se pudo preparar el origen PostgreSQL de M1.' }
    foreach ($ref in 'FIXTURE','FIXTURE_BAD') {
        $prefix = "TIC_SOURCE_${ref}_"
        $password = if ($ref -eq 'FIXTURE') { $readerPassword } else { [Guid]::NewGuid().ToString('N') }
        $values = @{ HOST = '127.0.0.1'; PORT = $port; DATABASE = 'tic_source_test'; USER = 'tic_origin_reader'; PASSWORD = $password; SSLMODE = 'disable' }
        foreach ($part in $values.Keys) { [Environment]::SetEnvironmentVariable($prefix + $part, [string]$values[$part], 'Process') }
    }
    $unreachable = [Net.Sockets.Socket]::new([Net.Sockets.AddressFamily]::InterNetwork, [Net.Sockets.SocketType]::Stream, [Net.Sockets.ProtocolType]::Tcp)
    $unreachable.Bind([Net.IPEndPoint]::new([Net.IPAddress]::Loopback, 0))
    $unreachablePort = $unreachable.LocalEndPoint.Port
    $env:TIC_SOURCE_UNREACHABLE_PORT = "$unreachablePort"
    $env:TIC_CATALOGO_POSTGRES_MAX_CONNECTIONS = '4'
    $env:TIC_CATALOGO_POSTGRES_ALLOWED_TARGETS = ConvertTo-Json -Compress @(
        @{ host = '127.0.0.1'; port = [int]$port; database = 'tic_source_test'; sslmode = 'disable' },
        @{ host = '127.0.0.1'; port = [int]$port; database = 'tic_source_test'; sslmode = 'verify-full' },
        @{ host = '127.0.0.1'; port = $unreachablePort; database = 'tic_source_test'; sslmode = 'disable' })
    $env:MYSQL_ROOT_PASSWORD = $mysqlRootPassword
    & docker run --detach --name $mysqlContainer --label 'tic.purpose=m1-mysql-verification' --publish '127.0.0.1::3306' --env MYSQL_ROOT_PASSWORD mysql:8.4 | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'No se pudo iniciar el MySQL temporal de M1-09.' }
    $mysqlCreated = $true
    $env:MYSQL_ROOT_PASSWORD = $null
    $mysqlReady = $false
    for ($attempt = 0; $attempt -lt 90; $attempt++) {
        & docker exec --env "MYSQL_PWD=$mysqlRootPassword" $mysqlContainer mysql -uroot '--host=127.0.0.1' --connect-timeout=5 -e 'SELECT 1' 2>$null | Out-Null
        if ($LASTEXITCODE -eq 0) { $mysqlReady = $true; break }
        Start-Sleep -Seconds 1
    }
    if (-not $mysqlReady) { throw 'El MySQL temporal no estuvo disponible a tiempo.' }
    $mysqlMapping = & docker port $mysqlContainer 3306/tcp
    if ($mysqlMapping -notmatch '^127\.0\.0\.1:(\d+)$') { throw 'El puerto MySQL temporal debe estar limitado a loopback.' }
    $mysqlPort = $Matches[1]
    $mysqlSql = "CREATE USER 'tic_mysql_reader'@'%' IDENTIFIED BY '$mysqlReaderPassword';`n" + (Get-Content -Raw -LiteralPath (Join-Path $repoRoot 'DataAnaliticsEnterprise/Backend/src/test/resources/mysql/origen_m109.sql'))
    $mysqlSql | & docker exec -i --env "MYSQL_PWD=$mysqlRootPassword" $mysqlContainer mysql -uroot '--host=127.0.0.1' --connect-timeout=5 | Out-Null
    if ($LASTEXITCODE -ne 0) { throw 'No se pudo preparar el origen MySQL de M1-09.' }
    $env:TIC_MYSQL_HOST = '127.0.0.1'; $env:TIC_MYSQL_PORT = "$mysqlPort"; $env:TIC_MYSQL_DATABASE = 'ventas_m109'
    $env:TIC_MYSQL_USER = 'tic_mysql_reader'; $env:TIC_MYSQL_PASSWORD = $mysqlReaderPassword
    $env:TIC_CATALOGO_MYSQL_ALLOWED_TARGETS = ConvertTo-Json -Compress @(@{ host = '127.0.0.1'; port = [int]$mysqlPort; database = 'ventas_m109'; sslmode = 'disable' })
    New-Item -ItemType Directory -Path $csvDirectory | Out-Null
    $env:TIC_CATALOGO_CSV_DIRECTORY = $csvDirectory
    $env:TIC_READS_ENABLED = 'true'; $env:TIC_READS_MAX_ROWS = '10000'; $env:TIC_READS_MAX_BYTES = '10485760'
    $env:TIC_READS_MAX_TIMEOUT_MS = '60000'; $env:TIC_READS_MAX_RECEIPTS_PER_PROJECT = '1000'; $env:TIC_READS_MAX_CONCURRENT = '2'
    $env:DB_URL = "jdbc:postgresql://127.0.0.1:$port/tic_tc_test"
    $env:DB_USER = 'tic_test_app'; $env:DB_PASSWORD = $appPassword
    $env:DB_UPGRADE_URL = "jdbc:postgresql://127.0.0.1:$port/tic_upgrade_test"
    $env:DB_RECONCILE_BASE = "jdbc:postgresql://127.0.0.1:$port/tic_reconcile_"
    $env:TC11_SOURCE_URL = "jdbc:postgresql://127.0.0.1:$port/tic_tc11_source"
    $env:TC11_SOURCE_USER = 'tic_tc11_source'; $env:TC11_SOURCE_PASSWORD = $sourcePassword
    $env:BOOTSTRAP_ADMIN_ENABLED = 'false'; $env:TIC_SECRETS_KEY_IDS = 'm1_test'; $env:TIC_SECRETS_ACTIVE_KEY_ID = 'm1_test'
    $keyBytes = [byte[]]::new(32); [Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($keyBytes)
    $env:TIC_SECRETS_KEY_M1_TEST = [Convert]::ToBase64String($keyBytes)
    $env:TIC_SECRETS_ALLOW_LOCAL_INSECURE = 'true'; $env:M2_WORKER_ENABLED = 'false'
    $arguments = @('-B','-ntp','-f','DataAnaliticsEnterprise/pom.xml','-Ppostgres-it')
    if ($SoloM2) { $arguments += '-Dtest=org.dataanaliticsent.Calidad.*Test' }
    $arguments += @('clean','verify')
    & mvn @arguments
    if ($LASTEXITCODE -ne 0) { throw 'Falló la verificación Maven. Revisa target/surefire-reports.' }
    if ($Navegador) {
        $org = [Guid]::NewGuid().ToString(); $project = [Guid]::NewGuid().ToString(); $user = [Guid]::NewGuid().ToString()
        $orgMember = [Guid]::NewGuid().ToString(); $projectMember = [Guid]::NewGuid().ToString(); $assignment = [Guid]::NewGuid().ToString()
        $fixture = @"
INSERT INTO contexto.organizacion(id,name) VALUES('$org','Empresa navegador QA');
INSERT INTO contexto.proyecto(id,organization_id,name) VALUES('$project','$org','Calidad navegador');
INSERT INTO identidad.usuario(id,email,display_name) VALUES('$user','$user@example.test','Calidad navegador QA');
INSERT INTO identidad.credencial_local(user_id,password_hash)
SELECT '$user',c.password_hash FROM identidad.credencial_local c JOIN identidad.usuario u ON u.id=c.user_id WHERE u.display_name='Prueba Calidad' LIMIT 1;
INSERT INTO contexto.membresia_organizacion(id,user_id,organization_id,assigned_by) VALUES('$orgMember','$user','$org','$user');
INSERT INTO contexto.membresia_proyecto(id,organization_membership_id,user_id,organization_id,project_id,assigned_by) VALUES('$projectMember','$orgMember','$user','$org','$project','$user');
INSERT INTO autorizacion.asignacion_rol(id,user_id,role_id,scope_type,project_membership_id,project_id,assigned_by)
SELECT '$assignment','$user',id,'PROJECT','$projectMember','$project','$user' FROM autorizacion.rol WHERE code='ANALISTA_CALIDAD';
INSERT INTO autorizacion.alcance_asignacion(id,role_assignment_id,project_id,resource_scope) VALUES('$([Guid]::NewGuid())','$assignment','$project','PROJECT');
"@
        $fixture | & docker exec -i $container psql -U tic_test_app -d tic_tc_test -v ON_ERROR_STOP=1 | Out-Null
        if ($LASTEXITCODE -ne 0) { throw 'No se pudo preparar el contexto aislado para navegador.' }
        $listener = [Net.Sockets.TcpListener]::new([Net.IPAddress]::Loopback,0)
        $listener.Start(); $httpPort = $listener.LocalEndpoint.Port; $listener.Stop()
        $env:M2_CSV_KEY = 'AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA='
        $env:SWAGGER_ENABLED = 'true'
        $env:M2_CSV_KEYS = ''; $env:M2_CSV_ACTIVE_KEY = 'v1'
        $env:QUALITY_E2E_EMAIL = "$user@example.test"; $env:QUALITY_E2E_PASSWORD = 'Frase sintetica de calidad 2026'
        $env:QUALITY_E2E_LEGACY_EMAIL = (& docker exec $container psql -U tic_test_app -d tic_tc_test -Atc "SELECT u.email FROM m2.csv_inputs i JOIN identidad.usuario u ON u.id=i.created_by WHERE i.name='Legado UI QA' LIMIT 1").Trim()
        if ($LASTEXITCODE -ne 0 -or -not $env:QUALITY_E2E_LEGACY_EMAIL) { throw 'Falta el CSV legado de la prueba aislada.' }
        $env:API_PROXY_TARGET = "http://127.0.0.1:$httpPort"
        $launch = @{
            FilePath = (Join-Path $env:JAVA_HOME 'bin/java'); PassThru = $true; WorkingDirectory = $repoRoot
            ArgumentList = @('-jar','DataAnaliticsEnterprise/target/DataAnaliticsEnterprise-1.0-SNAPSHOT.jar',"--server.port=$httpPort",'--server.servlet.session.cookie.secure=false')
            RedirectStandardOutput = (Join-Path $repoRoot 'DataAnaliticsEnterprise/target/m2-navegador-backend.log')
            RedirectStandardError = (Join-Path $repoRoot 'DataAnaliticsEnterprise/target/m2-navegador-backend-error.log')
        }
        if ($env:OS -eq 'Windows_NT') { $launch.FilePath += '.exe'; $launch.WindowStyle = 'Hidden' }
        $backendProcess = Start-Process @launch
        $listening = $false
        for ($attempt = 0; $attempt -lt 60; $attempt++) {
            if ($backendProcess.HasExited) { throw 'El backend temporal no pudo arrancar. Revisa target/m2-navegador-backend.log.' }
            try { $reply = Invoke-WebRequest -Uri "$env:API_PROXY_TARGET/api/v1/auth/me" -UseBasicParsing -TimeoutSec 1; $listening = $reply.StatusCode -eq 200 }
            catch { if ([int]$_.Exception.Response.StatusCode -eq 401) { $listening = $true } }
            if ($listening) { break }
            Start-Sleep -Milliseconds 500
        }
        if (-not $listening) { throw 'El backend temporal no respondio a tiempo.' }
        Push-Location -LiteralPath (Join-Path $repoRoot 'Frontend')
        try {
            & npm run test:e2e:quality-real
            if ($LASTEXITCODE -ne 0) { throw 'La prueba real de navegador de Calidad fallo.' }
        } finally { Pop-Location }
    }
    Write-Output 'Pruebas completadas sobre PostgreSQL temporal con rol sin superusuario.'
} finally {
    if ($backendProcess -and -not $backendProcess.HasExited) { Stop-Process -Id $backendProcess.Id -Force }
    if ($unreachable) { $unreachable.Dispose() }
    if ($mysqlCreated) {
        & docker rm --force --volumes $mysqlContainer | Out-Null
        if ($LASTEXITCODE -ne 0) { Write-Warning "No se pudo eliminar el contenedor temporal $mysqlContainer" }
    }
    if (Test-Path -LiteralPath $csvDirectory) { Remove-Item -LiteralPath $csvDirectory -Recurse -Force }
    if ($created) {
        & docker rm --force --volumes $container | Out-Null
        if ($LASTEXITCODE -ne 0) { Write-Warning "No se pudo eliminar el contenedor temporal $container" }
    }
    foreach ($name in $names) { [Environment]::SetEnvironmentVariable($name,$previous[$name],'Process') }
    $sql = $null; $adminPassword = $null; $appPassword = $null; $sourcePassword = $null; $readerPassword = $null; $mysqlRootPassword = $null; $mysqlReaderPassword = $null
    Pop-Location
}

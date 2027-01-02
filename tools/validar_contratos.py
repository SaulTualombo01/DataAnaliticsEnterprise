"""Valida contratos y ejemplos públicos sin acceder a fuentes ni a la base de plataforma."""
from pathlib import Path
from hashlib import sha256
import json
from jsonschema import Draft202012Validator, FormatChecker
from openapi_spec_validator import validate
from tc13_codec import record_bytes

ROOT = Path(__file__).resolve().parents[1]
FOLDER = ROOT / 'docs/contratos/tc13'
def validate_read(result):
    read=result['read']; rows=result['records']; counts=read['counts']
    assert counts['returned_rows']==len(rows)
    raw=record_bytes(rows)
    assert counts['serialized_bytes']==len(raw)
    assert [row['row_number'] for row in rows]==list(range(1,len(rows)+1))
    for row in rows: assert [cell['field_id'] for cell in row['values']]==read['field_ids']
    expected=counts['expected_rows']
    if expected is None or expected==0: assert counts['coverage_ratio'] is None
    else: assert abs(counts['coverage_ratio']-len(rows)/expected)<1e-12
    capture=read['capture']
    if capture:
        assert capture['content_hash_encoding']=='json_utf8_compact_v1'
        assert capture['content_hash']==sha256(raw).hexdigest() and capture['row_count']==len(rows)
        assert all(capture[key]==read[key] for key in ('organization_id','project_id','source_id','asset_id','metadata_version_id','field_ids'))
    if read['mode']=='live' or read['execution_state']=='FAILED': assert capture is None

def main():
    from validar_calidad import validar_calidad
    validar_calidad()
    schema=json.loads((FOLDER/'tc13.schema.json').read_text(encoding='utf-8'))
    Draft202012Validator.check_schema(schema)
    validate(json.loads((FOLDER/'tc13.openapi.json').read_text(encoding='utf-8')))
    examples=json.loads((FOLDER/'tc13.examples.json').read_text(encoding='utf-8'))
    for example in examples.values():
        Draft202012Validator({**schema,'$ref':'#/$defs/'+example['schema']},format_checker=FormatChecker()).validate(example['body'])
        if example['schema']=='ReadResponse': validate_read(example['body']['data'])
    identity_schema=json.loads((ROOT/'docs/contratos/mocks-identidad-contexto.schema.json').read_text(encoding='utf-8'))
    fixture=json.loads((ROOT/'Frontend/src/mocks/identidad-contexto.json').read_text(encoding='utf-8'))
    Draft202012Validator.check_schema(identity_schema)
    Draft202012Validator(identity_schema,format_checker=FormatChecker()).validate(fixture)
    assert fixture['kind']=='mock' and len({context['organization_id'] for context in fixture['contexts']})==1
    assert len({context['project_id'] for context in fixture['contexts']})==len(fixture['contexts'])
    m1=ROOT/'docs/contratos/m1'
    m1_schema=json.loads((m1/'catalogo-http.schema.json').read_text(encoding='utf-8'))
    m1_spec=json.loads((m1/'catalogo-http.openapi.json').read_text(encoding='utf-8'))
    assert m1_spec['info']['version']=='1.0.0'
    validate(m1_spec); Draft202012Validator.check_schema(m1_schema)
    m1_examples=json.loads((m1/'catalogo.examples.json').read_text(encoding='utf-8'))
    for example in m1_examples.values():
        Draft202012Validator({**m1_schema,'$ref':'#/$defs/'+example['schema']},format_checker=FormatChecker()).validate(example['body'])
    # M1 keeps its public files at their existing paths for its tools; detect drift after integration.
    for filename in ('catalogo-http.openapi.json','catalogo-http.schema.json'):
        source=ROOT/'docs/contratos'/filename
        if source.exists(): assert source.read_bytes()==(m1/filename).read_bytes(),filename
    print(f'OpenAPI TC13 válido; {len(examples)} ejemplos y fixture de identidad/contexto válidos.')
    grants=json.loads((FOLDER/'content-grants.schema.json').read_text(encoding='utf-8'))
    Draft202012Validator.check_schema(grants);validate(json.loads((FOLDER/'content-grants.openapi.json').read_text(encoding='utf-8')))
    for sample in json.loads((FOLDER/'content-grants.examples.json').read_text(encoding='utf-8')).values():
        Draft202012Validator({**grants,'$ref':'#/$defs/'+sample['schema']},format_checker=FormatChecker()).validate(sample['body'])
    for label,evidence in [('backend',ROOT/'DataAnaliticsEnterprise/target/contract-evidence/tc12.json'),('browser',ROOT/'Frontend/test-results/tc12-browser-contracts.json')]:
        if not evidence.exists():continue
        responses=json.loads(evidence.read_text(encoding='utf-8'))
        for response in responses:
            body=response['body'];defs=grants if response['schema'].startswith('Grant') else schema
            Draft202012Validator({**defs,'$ref':'#/$defs/'+response['schema']},format_checker=FormatChecker()).validate(body)
            assert response['request_id_header']==body.get('request_id',body.get('meta',{}).get('request_id'))
            if response['schema']=='ReadResponse':validate_read(body['data'])
            if response['schema']=='ReceiptResponse':assert not set(body['data'])&{'records','rows','values'}
        print(f'TC-12 {label}: {len(responses)} respuestas HTTP y bytes canónicos válidos.')
    print(f'OpenAPI M1 válido; {len(m1_examples)} ejemplos válidos. Base técnica v1.0.0.')
    m1_evidence=ROOT/'DataAnaliticsEnterprise/target/contract-evidence/m104.json'
    if m1_evidence.exists():
        responses=json.loads(m1_evidence.read_text(encoding='utf-8'))
        for response in responses:
            body=response['body']
            Draft202012Validator({**m1_schema,'$ref':'#/$defs/'+response['schema']},format_checker=FormatChecker()).validate(body)
            assert response['request_id_header']==body.get('request_id',body.get('meta',{}).get('request_id'))
            if response['schema']=='FieldList':
                assert len(body['data'])==body['meta']['page_info']['returned_count']
        print(f'M1: {len(responses)} respuestas HTTP reales válidas.')
    else: print('M1: no hay evidencia HTTP local; se validaron contratos y ejemplos.')
    sources_path=ROOT/'docs/contratos/m1/fuentes.schema.json'
    sources=json.loads(sources_path.read_text(encoding='utf-8'))
    Draft202012Validator.check_schema(sources)
    validate(json.loads((sources_path.parent/'fuentes.openapi.json').read_text(encoding='utf-8')))
    samples=json.loads((sources_path.parent/'fuentes.examples.json').read_text(encoding='utf-8'))
    for sample in samples.values():
        Draft202012Validator({**sources,'$ref':'#/$defs/'+sample['schema']},format_checker=FormatChecker()).validate(sample['body'])
    evidence=ROOT/'DataAnaliticsEnterprise/target/contract-evidence/m105.json'
    count=0
    if evidence.exists():
        responses=json.loads(evidence.read_text(encoding='utf-8'));count=len(responses)
        for response in responses:
            body=response['body']
            Draft202012Validator({**sources,'$ref':'#/$defs/'+response['schema']},format_checker=FormatChecker()).validate(body)
            assert response['request_id_header']==body.get('request_id',body.get('meta',{}).get('request_id'))
            if response['schema']=='SourceList':assert len(body['data'])==body['meta']['page_info']['returned_count']
    print(f'M1-05: contratos y {len(samples)} ejemplos validos; {count} respuestas HTTP reales validadas.')
    connection_folder=ROOT/'docs/contratos/m1'
    connection=json.loads((connection_folder/'conexion.schema.json').read_text(encoding='utf-8'))
    Draft202012Validator.check_schema(connection)
    validate(json.loads((connection_folder/'conexion.openapi.json').read_text(encoding='utf-8')))
    samples=json.loads((connection_folder/'conexion.examples.json').read_text(encoding='utf-8'))
    for sample in samples.values():
        Draft202012Validator({**connection,'$ref':'#/$defs/'+sample['schema']},format_checker=FormatChecker()).validate(sample['body'])
    evidence=ROOT/'DataAnaliticsEnterprise/target/contract-evidence/m106.json'
    count=0
    if evidence.exists():
        responses=json.loads(evidence.read_text(encoding='utf-8'));count=len(responses)
        for response in responses:
            body=response['body']
            Draft202012Validator({**connection,'$ref':'#/$defs/'+response['schema']},format_checker=FormatChecker()).validate(body)
            assert response['request_id_header']==body.get('request_id',body.get('meta',{}).get('request_id'))
            if response['schema']!='Problem':
                assert not set(body['data'])&{'username','password','ciphertext','nonce','key_id','credential_ref','reference_id'}
    print(f'M1-06: contratos y {len(samples)} ejemplos validos; {count} respuestas HTTP reales validadas sin secretos.')
    csv_schema=json.loads((connection_folder/'csv.schema.json').read_text(encoding='utf-8'))
    Draft202012Validator.check_schema(csv_schema)
    validate(json.loads((connection_folder/'csv.openapi.json').read_text(encoding='utf-8')))
    samples=json.loads((connection_folder/'csv.examples.json').read_text(encoding='utf-8'))
    for sample in samples.values():
        Draft202012Validator({**csv_schema,'$ref':'#/$defs/'+sample['schema']},format_checker=FormatChecker()).validate(sample['body'])
    evidence=ROOT/'DataAnaliticsEnterprise/target/contract-evidence/m107.json'
    count=0
    if evidence.exists():
        responses=json.loads(evidence.read_text(encoding='utf-8'));count=len(responses)
        for response in responses:
            body=response['body']
            Draft202012Validator({**csv_schema,'$ref':'#/$defs/'+response['schema']},format_checker=FormatChecker()).validate(body)
            assert response['request_id_header']==body.get('request_id',body.get('meta',{}).get('request_id'))
            assert 'NO_EXPONER_CELDA' not in json.dumps(body)
            if response['schema']!='Problem':assert not set(body['data'])&{'records','rows','values','path','password','credential_ref'}
    print(f'M1-07: contratos y {len(samples)} ejemplos validos; {count} respuestas HTTP reales validadas sin celdas.')
    json_schema=json.loads((connection_folder/'json.schema.json').read_text(encoding='utf-8'))
    Draft202012Validator.check_schema(json_schema)
    validate(json.loads((connection_folder/'json.openapi.json').read_text(encoding='utf-8')))
    samples=json.loads((connection_folder/'json.examples.json').read_text(encoding='utf-8'))
    for sample in samples.values():
        Draft202012Validator({**json_schema,'$ref':'#/$defs/'+sample['schema']},format_checker=FormatChecker()).validate(sample['body'])
    evidence=ROOT/'DataAnaliticsEnterprise/target/contract-evidence/m110.json'
    count=0
    if evidence.exists():
        responses=json.loads(evidence.read_text(encoding='utf-8'));count=len(responses)
        for response in responses:
            body=response['body']
            Draft202012Validator({**json_schema,'$ref':'#/$defs/'+response['schema']},format_checker=FormatChecker()).validate(body)
            assert response['request_id_header']==body.get('request_id',body.get('meta',{}).get('request_id'))
            assert 'NO_EXPONER_CELDA' not in json.dumps(body)
            if response['schema']!='Problem':assert not set(body['data'])&{'records','rows','values','path','password','credential_ref'}
    print(f'M1-10: contratos y {len(samples)} ejemplos validos; {count} respuestas HTTP reales validadas sin valores.')
    discovery=json.loads((connection_folder/'postgres-discovery.schema.json').read_text(encoding='utf-8'))
    Draft202012Validator.check_schema(discovery)
    validate(json.loads((connection_folder/'postgres-discovery.openapi.json').read_text(encoding='utf-8')))
    samples=json.loads((connection_folder/'postgres-discovery.examples.json').read_text(encoding='utf-8'))
    for sample in samples.values():
        Draft202012Validator({**discovery,'$ref':'#/$defs/'+sample['schema']},format_checker=FormatChecker()).validate(sample['body'])
    capture=ROOT/'Frontend/test-results/m108-contracts.json'
    count=0
    if capture.exists():
        responses=json.loads(capture.read_text(encoding='utf-8'));count=len(responses)
        for response in responses:
            body=response['body']
            Draft202012Validator({**discovery,'$ref':'#/$defs/'+response['schema']},format_checker=FormatChecker()).validate(body)
            assert response['request_id_header']==body.get('request_id',body.get('meta',{}).get('request_id'))
            assert 'M108_NEVER_COPY_ROW' not in json.dumps(body)
    print(f'M1-08: contrato descubrimiento PostgreSQL y {len(samples)} ejemplos validos; {count} respuestas HTTP reales validadas.')
    contexto_path=ROOT/'docs/contratos/contexto.schema.json'
    if contexto_path.exists():
        contexto=json.loads(contexto_path.read_text(encoding='utf-8'))
        Draft202012Validator.check_schema(contexto)
        validate(json.loads((ROOT/'docs/contratos/contexto.openapi.json').read_text(encoding='utf-8')))
        evidence=ROOT/'DataAnaliticsEnterprise/target/contract-evidence/contexto.json'
        if evidence.exists():
            responses=json.loads(evidence.read_text(encoding='utf-8'))
            for response in responses:
                body=response['body']
                Draft202012Validator({**contexto,'$ref':'#/$defs/'+response['schema']},format_checker=FormatChecker()).validate(body)
                assert response['request_id_header']==body.get('request_id',body.get('meta',{}).get('request_id'))
                if response['schema'].endswith('List'):
                    assert len(body['data'])==body['meta']['page_info']['returned_count']
            print(f'Contexto: {len(responses)} respuestas HTTP reales válidas.')
        else: print('OpenAPI/Schema de contexto válidos; no hay evidencia HTTP local para validar en este checkout.')

    accounts_path=ROOT/'docs/contratos/cuentas.schema.json'
    if accounts_path.exists():
        accounts=json.loads(accounts_path.read_text(encoding='utf-8'))
        Draft202012Validator.check_schema(accounts)
        validate(json.loads((ROOT/'docs/contratos/cuentas.openapi.json').read_text(encoding='utf-8')))
        samples=json.loads((ROOT/'docs/contratos/cuentas.examples.json').read_text(encoding='utf-8'))
        for sample in samples.values():
            Draft202012Validator({**accounts,'$ref':'#/$defs/'+sample['schema']},format_checker=FormatChecker()).validate(sample['body'])
        evidence=ROOT/'DataAnaliticsEnterprise/target/contract-evidence/cuentas.json'
        count=0
        if evidence.exists():
            responses=json.loads(evidence.read_text(encoding='utf-8'))
            for response in responses:
                body=response['body']
                Draft202012Validator({**accounts,'$ref':'#/$defs/'+response['schema']},format_checker=FormatChecker()).validate(body)
                assert response['request_id_header']==body.get('request_id',body.get('meta',{}).get('request_id'))
                assert 'activation_token' not in json.dumps(body) and 'password_hash' not in json.dumps(body)
                if response['schema'].endswith('List'):
                    assert len(body['data'])==body['meta']['page_info']['returned_count']
            count=len(responses)
        print(f'Cuentas: OpenAPI/Schema válidos; {len(samples)} ejemplos y {count} respuestas HTTP sin secretos válidos.')

    path=ROOT/'docs/contratos/participacion.schema.json'
    if path.exists():
        participation=json.loads(path.read_text(encoding='utf-8'))
        Draft202012Validator.check_schema(participation)
        validate(json.loads((ROOT/'docs/contratos/participacion.openapi.json').read_text(encoding='utf-8')))
        samples=json.loads((ROOT/'docs/contratos/participacion.examples.json').read_text(encoding='utf-8'))
        for sample in samples.values():
            Draft202012Validator({**participation,'$ref':'#/$defs/'+sample['schema']},format_checker=FormatChecker()).validate(sample['body'])
        evidence=ROOT/'DataAnaliticsEnterprise/target/contract-evidence/participacion.json'
        count=0
        if evidence.exists():
            responses=json.loads(evidence.read_text(encoding='utf-8'))
            for response in responses:
                body=response['body']
                Draft202012Validator({**participation,'$ref':'#/$defs/'+response['schema']},format_checker=FormatChecker()).validate(body)
                assert response['request_id_header']==body.get('request_id',body.get('meta',{}).get('request_id'))
                if 'page_info' in body.get('meta',{}): assert len(body['data'])==body['meta']['page_info']['returned_count']
                assert 'password_hash' not in json.dumps(body) and 'activation_token' not in json.dumps(body)
            count=len(responses)
        print(f'Participacion: OpenAPI/Schema validos; {len(samples)} ejemplos y {count} respuestas HTTP validas.')

        admin_evidence=ROOT/'DataAnaliticsEnterprise/target/contract-evidence/administracion.json'
        if admin_evidence.exists():
            responses=json.loads(admin_evidence.read_text(encoding='utf-8'))
            for response in responses:
                body=response['body']
                Draft202012Validator({**participation,'$ref':'#/$defs/'+response['schema']},format_checker=FormatChecker()).validate(body)
                assert response['request_id_header']==body.get('request_id',body.get('meta',{}).get('request_id'))
                assert 'activation_token' not in json.dumps(body) and 'password_hash' not in json.dumps(body)
            print(f'TC-10: {len(responses)} respuestas HTTP de capacidades/rol vigente validas.')

if __name__=='__main__': main()

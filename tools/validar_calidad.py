"""Comprueba el contrato de M2 y ejemplos sintéticos, sin consultar CSV ni bases de usuarios."""
from pathlib import Path
import json
from jsonschema import Draft202012Validator, FormatChecker
from openapi_spec_validator import validate


def validar_calidad():
    folder = Path(__file__).resolve().parents[1] / 'docs/contratos/m2'
    schema = json.loads((folder / 'quality.schema.json').read_text(encoding='utf-8'))
    spec = json.loads((folder / 'quality.openapi.json').read_text(encoding='utf-8'))
    Draft202012Validator.check_schema(schema)
    validate(spec)
    packaged = folder.parents[2] / 'DataAnaliticsEnterprise/Backend/src/main/resources/static/docs/calidad/quality.openapi.json'
    assert packaged.read_bytes() == (folder / 'quality.openapi.json').read_bytes(), 'El contrato empacado de Swagger difiere del contrato versionado.'
    examples = json.loads((folder / 'quality.examples.json').read_text(encoding='utf-8'))
    for example in examples.values():
        Draft202012Validator({**schema, '$ref': '#/$defs/' + example['schema']}, format_checker=FormatChecker()).validate(example['body'])
    operations = [operation for path in spec['paths'].values() for operation in path.values()]
    assert len(operations) == 19
    assert len({operation['operationId'] for operation in operations}) == 19
    for path, methods in spec['paths'].items():
        assert path.startswith('/api/v1/projects/{project}/')
        for method, operation in methods.items():
            if method in ('post', 'patch', 'delete'):
                assert any(parameter['name'] == 'X-CSRF-TOKEN' and parameter['required'] for parameter in operation['parameters'])
    print(f'M2: OpenAPI autocontenido válido, {len(operations)} operaciones y {len(examples)} ejemplos válidos.')


if __name__ == '__main__':
    validar_calidad()

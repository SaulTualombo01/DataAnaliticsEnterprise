import {describe,it,expect} from 'vitest';
import {fieldIssue, fieldType, maxFields, suggestTypes, validateFields} from '../src/modules/calidad/ruleFields';
import type {Asset} from '../src/modules/calidad/api';

const asset: Asset = {id:'csv',name:'Clientes',metadata_version_id:'v1',fields:['edad','correo','correo_alt','nombre','nombre_alt','fecha'],scope:{column_types:{edad:'NUMBER',correo:'EMAIL',correo_alt:'EMAIL',nombre:'TEXT',nombre_alt:'TEXT',fecha:'DATE'}}};
describe('compatibilidad de campos de Calidad',()=>{
    it.each([['NUMBER_RANGE','edad'],['EMAIL','correo'],['WITHIN_AGE','fecha']])('permite %s en %s', (kind,field)=>{
        expect(fieldIssue(asset,kind,field,[])).toBeUndefined();
        expect(()=>validateFields(asset,kind,[field])).not.toThrow();
    });
    it.each([['NUMBER_RANGE','correo'],['EMAIL','edad'],['EMAIL','nombre'],['WITHIN_AGE','correo']])('impide %s en %s', (kind,field)=>{
        expect(fieldIssue(asset,kind,field,[])).toBeTruthy();
        expect(()=>validateFields(asset,kind,[field])).toThrow();
    });
    it('impide múltiples campos en reglas simples y exige dos compatibles al comparar',()=>{
        expect(()=>validateFields(asset,'EMAIL',['correo','correo_alt'])).toThrow();
        expect(()=>validateFields(asset,'FIELD_EQUALS',['nombre'])).toThrow();
        expect(()=>validateFields(asset,'FIELD_EQUALS',['edad','nombre'])).toThrow();
        expect(()=>validateFields(asset,'FIELD_EQUALS',['nombre','nombre_alt'])).not.toThrow();
        expect(()=>validateFields(asset,'REQUIRED',asset.fields)).not.toThrow();
        expect(maxFields('UNIQUE_KEY')).toBe(20);
    });
    it('sugiere tipos conservando identificadores y respeta la corrección manual a Texto',()=>{
        expect(suggestTypes(['id','edad','correo','codigo'],[['001','20','incorrecto','123'],['002','21','ana@example.test','124']]))
            .toEqual({id:'TEXT',edad:'NUMBER',correo:'EMAIL',codigo:'TEXT'});
        expect(fieldType('correo',{correo:'TEXT'})).toBe('TEXT');
        expect(fieldType('contacto',{contacto:'EMAIL'})).toBe('EMAIL');
    });
    it('utiliza el perfil resuelto del CSV conservando la declaración original',()=>{
        const legacy: Asset = {...asset,scope:{column_types:{correo:'TEXT',edad:'TEXT'},rule_column_types:{correo:'EMAIL',edad:'NUMBER'},types_confirmed:false}};
        expect(fieldIssue(legacy,'EMAIL','correo',[])).toBeUndefined();
        expect(fieldIssue(legacy,'NUMBER_RANGE','edad',[])).toBeUndefined();
        expect(legacy.scope?.column_types).toEqual({correo:'TEXT',edad:'TEXT'});
        expect(suggestTypes(['edad','correo'],[['veinte','incorrecto']])).toEqual({edad:'NUMBER',correo:'EMAIL'});
    });
});

"""Mock local explícito de las dos consultas M1-04; no implementa autenticación."""
from pathlib import Path
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlsplit, parse_qs
import argparse
import copy
import json
import re
import uuid

EXAMPLES=json.loads((Path(__file__).resolve().parent.parent/'docs/contratos/mocks/catalogo.examples.json').read_text(encoding='utf-8'))
UUID_PATTERN=re.compile(r'[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}')

class Handler(BaseHTTPRequestHandler):
    def log_message(self,*args): pass
    def send_case(self,name,body=None):
        case=EXAMPLES[name]; result=copy.deepcopy(case['body'] if body is None else body)
        supplied=self.headers.get('X-Request-Id','')
        request_id=supplied if UUID_PATTERN.fullmatch(supplied) else str(uuid.uuid4())
        if case['status']==200: result['meta']['request_id']=request_id
        else: result.update(request_id=request_id,instance='urn:request:'+request_id)
        payload=json.dumps(result,ensure_ascii=False).encode('utf-8')
        self.send_response(case['status'])
        self.send_header('Content-Type','application/json; charset=utf-8' if case['status']==200 else 'application/problem+json; charset=utf-8')
        self.send_header('X-Request-Id',request_id); self.send_header('X-Mock-Response','true')
        self.send_header('Cache-Control','no-store'); self.send_header('Content-Length',str(len(payload)))
        if self.server.allow_origin: self.send_header('Access-Control-Allow-Origin',self.server.allow_origin)
        self.end_headers(); self.wfile.write(payload)
    def invalid(self,field,code='FORMAT',location='query'):
        body=copy.deepcopy(EXAMPLES['validation']['body'])
        body['errors']=[{'location':location,'field':field,'code':code,'message':'Revisa el parámetro indicado'}]
        self.send_case('validation',body)
    def do_GET(self):
        scenario=self.headers.get('X-Mock-Scenario','normal')
        if scenario in ('denied','unauthenticated','not_found','unavailable'): return self.send_case(scenario)
        if scenario not in ('normal','empty'): return self.invalid('query','UNSUPPORTED')
        url=urlsplit(self.path)
        route=re.fullmatch(r'/api/v1/projects/([^/]+)/assets/([^/]+)(/fields)?',url.path)
        if not route: return self.send_case('not_found')
        project,asset,fields=route.groups()
        if not UUID_PATTERN.fullmatch(project) or not UUID_PATTERN.fullmatch(asset):
            return self.invalid('asset_id' if UUID_PATTERN.fullmatch(project) else 'project_id','FORMAT','path')
        expected=EXAMPLES['asset_ok']['body']['data']
        if project!=expected['project_id'] or asset!=expected['id']: return self.send_case('not_found')
        query=parse_qs(url.query,keep_blank_values=True)
        allowed={'metadata_version_id','page','page_size','sort'} if fields else set()
        if any(k not in allowed for k in query): return self.invalid('query','UNSUPPORTED')
        if any(len(v)!=1 for v in query.values()): return self.invalid('query','DUPLICATE')
        if not fields: return self.send_case('asset_ok')
        version=query.get('metadata_version_id',[''])[0]
        if not version: return self.invalid('metadata_version_id','REQUIRED')
        if not UUID_PATTERN.fullmatch(version): return self.invalid('metadata_version_id')
        if version!=expected['metadata_version_id']: return self.send_case('not_found')
        if query.get('sort',['position,id'])[0]!='position,id': return self.invalid('sort','ENUM')
        values={}
        for key,default,maximum in (('page',1,2147483647),('page_size',25,100)):
            raw=query.get(key,[str(default)])[0]
            if not re.fullmatch(r'[0-9]+',raw) or len(raw)>10: return self.invalid(key)
            value=int(raw)
            if value<1 or value>maximum: return self.invalid(key,'RANGE')
            values[key]=value
        body=copy.deepcopy(EXAMPLES['fields_empty' if scenario=='empty' else 'fields_ok']['body'])
        data=body['data']; offset=(values['page']-1)*values['page_size']
        body['data']=data[offset:offset+values['page_size']]
        body['meta']['page_info']={'page':values['page'],'page_size':values['page_size'],
                'returned_count':len(body['data']),'has_next':offset+values['page_size']<len(data)}
        self.send_case('fields_ok',body)

if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--port',type=int,default=8089)
    parser.add_argument('--allow-origin',help='Origen frontend explícito; sin cookies ni CORS por defecto')
    args=parser.parse_args()
    server=ThreadingHTTPServer(('127.0.0.1',args.port),Handler); server.allow_origin=args.allow_origin
    print(f'MOCK_PORT={server.server_port}',flush=True)
    print('SOLO RESPUESTAS SINTÉTICAS; NO ES SEGURIDAD REAL',flush=True)
    try: server.serve_forever()
    except KeyboardInterrupt: pass
    finally: server.server_close()

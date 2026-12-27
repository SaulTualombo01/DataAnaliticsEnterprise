"""Consumidor M1-04 por cookie real o mock explícito; sin credenciales en argumentos."""
import argparse
import getpass
import http.cookiejar
import json
import urllib.error
import urllib.parse
import urllib.request
import uuid

def consumir(args):
    parsed=urllib.parse.urlsplit(args.base_url)
    if parsed.scheme not in ('http','https') or not parsed.hostname or parsed.username or parsed.password or parsed.query or parsed.fragment:
        raise ValueError('URL base inválida')
    if parsed.scheme=='http' and parsed.hostname not in ('localhost','127.0.0.1','::1'):
        raise ValueError('Usa HTTPS fuera del equipo local')
    if not 1<=args.page_size<=100: raise ValueError('page-size debe estar entre 1 y 100')
    for value in (args.project,args.asset):
        if str(uuid.UUID(value))!=value: raise ValueError('Usa identificadores UUID canónicos')
    opener=urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))
    headers={'X-Mock-Scenario':args.scenario} if args.mock else {}
    def request(path,data=None,extra=None):
        req=urllib.request.Request(args.base_url.rstrip('/')+path,data=data,headers={**headers,**(extra or {})})
        try:
            with opener.open(req,timeout=20) as response:
                if args.mock and response.headers.get('X-Mock-Response')!='true': raise ValueError('El servidor no identifica su respuesta como mock')
                body=json.loads(response.read())
                if response.headers.get('X-Request-Id')!=body.get('meta',{}).get('request_id'): raise ValueError('Correlación inválida')
                return body
        except urllib.error.HTTPError as error:
            try: body=json.loads(error.read())
            except (ValueError,UnicodeError): body={'code':'INVALID_RESPONSE'}
            raise ValueError(json.dumps({'status':error.code,'code':body.get('code'),'request_id':body.get('request_id')},ensure_ascii=False)) from None
    if not args.mock:
        token=request('/api/v1/auth/csrf')['data']
        email=args.email or input('Correo: ')
        password=getpass.getpass('Contraseña: ')
        form=urllib.parse.urlencode({'email':email,'password':password}).encode('utf-8')
        request('/api/v1/auth/login',form,{'Content-Type':'application/x-www-form-urlencoded',token['header_name']:token['token']})
    route=f'/api/v1/projects/{args.project}/assets/{args.asset}'
    asset=request(route)['data']; version=asset['metadata_version_id']
    fields=[]; seen=set()
    for page in range(1,10001):
        query=urllib.parse.urlencode({'metadata_version_id':version,'page':page,'page_size':args.page_size,'sort':'position,id'})
        response=request(route+'/fields?'+query); rows=response['data']; info=response['meta']['page_info']
        if info['page']!=page or info['page_size']!=args.page_size or info['returned_count']!=len(rows): raise ValueError('Paginación incoherente')
        for row in rows:
            if row['metadata_version_id']!=version or row['asset_id']!=args.asset or row['project_id']!=args.project or row['id'] in seen:
                raise ValueError('Campo fuera del contexto o duplicado')
            seen.add(row['id']); fields.append(row)
        if not info['has_next']: break
        if not rows: raise ValueError('Página vacía anuncia continuación')
    else: raise ValueError('Se alcanzó el límite de páginas del consumidor')
    return {'mode':'mock' if args.mock else 'real','asset':asset,'fields':fields,'field_count':len(fields)}

if __name__=='__main__':
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--base-url',default='http://127.0.0.1:8080')
    parser.add_argument('--project',required=True); parser.add_argument('--asset',required=True)
    parser.add_argument('--email'); parser.add_argument('--page-size',type=int,default=25)
    parser.add_argument('--mock',action='store_true'); parser.add_argument('--scenario',choices=['normal','empty','denied','unauthenticated','not_found','unavailable'],default='normal')
    args=parser.parse_args()
    if not args.mock and args.scenario!='normal': parser.error('Los escenarios son exclusivos de --mock')
    try: print(json.dumps(consumir(args),ensure_ascii=False,indent=2))
    except (ValueError,OSError,KeyError,TypeError) as error: parser.exit(1,str(error)+'\n')

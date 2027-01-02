package org.dataanaliticsent.Catalogo;

import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import org.dataanaliticsent.Catalogo.internal.dominio.RepositorioCatalogo;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;

@Tag("postgres")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "server.servlet.session.cookie.secure=false","tic.auth.login-ip-limit=500"})
class FuentesHttpPostgresTests {
    static final String PASSWORD="PruebaFuentes!2026";
    static final Map<String,String> CONFIG=Map.of("host","db.example.test","port","5432","database","empresa");
    static final List<Map<String,Object>> evidence=Collections.synchronizedList(new ArrayList<>());
    @Value("${local.server.port}") int port;
    @Autowired JdbcClient jdbc;
    @Autowired PasswordEncoder encoder;
    @Autowired ObjectMapper json;
    @Autowired RepositorioCatalogo repo;
    @AfterAll static void evidencia() throws Exception {
        var path=Path.of("target/contract-evidence/m105.json");Files.createDirectories(path.getParent());
        Files.writeString(path,new ObjectMapper().writeValueAsString(evidence),StandardCharsets.UTF_8);
    }
    record F(UUID user,String email,UUID org,UUID project,UUID assignment){}
    private F fixture(String role){
        UUID user=UUID.randomUUID(),org=UUID.randomUUID(),project=UUID.randomUUID(),om=UUID.randomUUID(),pm=UUID.randomUUID(),assignment=UUID.randomUUID();
        String email=user+"@example.test";
        jdbc.sql("INSERT INTO identidad.usuario(id,email,display_name) VALUES(:id,:email,'Fuentes HTTP')").param("id",user).param("email",email).update();
        jdbc.sql("INSERT INTO identidad.credencial_local(user_id,password_hash) VALUES(:id,:hash)").param("id",user).param("hash",encoder.encode(PASSWORD)).update();
        jdbc.sql("INSERT INTO contexto.organizacion(id,name) VALUES(:id,'Fuentes')").param("id",org).update();
        jdbc.sql("INSERT INTO contexto.proyecto(id,organization_id,name) VALUES(:id,:org,'Fuentes')").param("id",project).param("org",org).update();
        jdbc.sql("INSERT INTO contexto.membresia_organizacion(id,user_id,organization_id,assigned_by) VALUES(:id,:user,:org,:user)").param("id",om).param("user",user).param("org",org).update();
        jdbc.sql("INSERT INTO contexto.membresia_proyecto(id,organization_membership_id,user_id,organization_id,project_id,assigned_by) VALUES(:id,:om,:user,:org,:project,:user)").param("id",pm).param("om",om).param("user",user).param("org",org).param("project",project).update();
        jdbc.sql("INSERT INTO autorizacion.asignacion_rol(id,user_id,role_id,scope_type,project_membership_id,project_id,assigned_by) SELECT :id,:user,id,'PROJECT',:member,:project,:user FROM autorizacion.rol WHERE code=:role")
            .param("id",assignment).param("user",user).param("member",pm).param("project",project).param("role",role).update();
        jdbc.sql("INSERT INTO autorizacion.alcance_asignacion(id,role_assignment_id,project_id,resource_scope) VALUES(:id,:assignment,:project,'PROJECT')").param("id",UUID.randomUUID()).param("assignment",assignment).param("project",project).update();
        return new F(user,email,org,project,assignment);
    }
    private String ruta(F f){return "/api/v1/projects/"+f.project()+"/sources";}
    private Browser sesion(F f)throws Exception{var b=new Browser();assertEquals(200,b.login(f.email(),PASSWORD).statusCode());return b;}
    private String alta(String name){return json.writeValueAsString(Map.of("name",name,"type","postgresql","configuration",CONFIG,"reason","Registro de prueba"));}
    private String edit(String name,long rev,Map<String,String> config){return json.writeValueAsString(Map.of("name",name,"expected_revision",rev,"configuration",config,"reason","Edición de prueba"));}
    private HttpResponse<String> write(Browser b,String method,String path,String body)throws Exception{
        var token=b.csrf();return b.request(method,path,body,"application/json",Map.of((String)token.get("header_name"),(String)token.get("token")));
    }
    private UUID crear(Browser b,F f,String name)throws Exception{var r=write(b,"POST",ruta(f),alta(name));assertEquals(201,r.statusCode(),r.body());return UUID.fromString((String)data(r).get("id"));}
    private HttpResponse<String> state(Browser b,F f,UUID id,String op,long rev)throws Exception{return write(b,"POST",ruta(f)+"/"+id+"/"+op,json.writeValueAsString(Map.of("expected_revision",rev,"reason","Transición de prueba")));}
    private long count(F f){return jdbc.sql("SELECT count(*) FROM catalogo.fuente WHERE project_id=:id").param("id",f.project()).query(Long.class).single();}
    private long events(F f,String action){return jdbc.sql("SELECT count(*) FROM auditoria.evento WHERE project_id=:id AND action=:action").param("id",f.project()).param("action",action).query(Long.class).single();}
    private Map<String,Object> page(HttpResponse<String> r){return map(map(body(r).get("meta")).get("page_info"));}
    @SuppressWarnings("unchecked") private static Map<String,Object> map(Object o){return (Map<String,Object>)o;}
    @SuppressWarnings("unchecked") private List<Map<String,Object>> rows(HttpResponse<String> r){return (List<Map<String,Object>>)body(r).get("data");}
    private void scope(F f,String type,UUID resource){
        jdbc.sql("DELETE FROM autorizacion.alcance_asignacion WHERE role_assignment_id=:id").param("id",f.assignment()).update();
        String column=type.equals("SOURCE")?"source_id":"asset_id";
        jdbc.sql("INSERT INTO autorizacion.alcance_asignacion(id,role_assignment_id,project_id,resource_scope,"+column+") VALUES(:id,:assignment,:project,:type,:resource)")
            .param("id",UUID.randomUUID()).param("assignment",f.assignment()).param("project",f.project()).param("type",type).param("resource",resource).update();
    }
    @Test void creaDeshabilitadaYAuditaConActorYCorrelacionDelServidor()throws Exception{
        F f=fixture("GESTOR_CATALOGO");
        try(var b=sesion(f)){
            var t=b.csrf();String request=UUID.randomUUID().toString();
            var r=b.request("POST",ruta(f),alta("Ventas"),"application/json",Map.of((String)t.get("header_name"),(String)t.get("token"),"X-Request-Id",request));
            assertEquals(201,r.statusCode());UUID id=UUID.fromString((String)data(r).get("id"));
            assertEquals(ruta(f)+"/"+id,r.headers().firstValue("Location").orElseThrow());assertEquals("disabled",data(r).get("status"));assertEquals(0,((Number)data(r).get("revision")).intValue());
            assertFalse(r.body().contains("configuration"));assertFalse(r.body().contains("credential"));
            assertEquals(f.user(),jdbc.sql("SELECT actor_id FROM auditoria.evento WHERE resource_id=:id").param("id",id).query(UUID.class).single());
            assertEquals(UUID.fromString(request),jdbc.sql("SELECT request_id FROM auditoria.evento WHERE resource_id=:id").param("id",id).query(UUID.class).single());
            var detail=b.get(ruta(f)+"/"+id);assertEquals(200,detail.statusCode());assertEquals(CONFIG,data(detail).get("configuration"));assertEquals(f.org().toString(),data(detail).get("organization_id"));
            String audit=jdbc.sql("SELECT safe_details::text FROM auditoria.evento WHERE resource_id=:id").param("id",id).query(String.class).single();assertFalse(audit.contains("db.example.test"));
        }
    }
    @Test void estadosConservanIdentidadYRetiroEsTerminalIdempotente()throws Exception{
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f)){
            UUID id=crear(b,f,"Estados");assertEquals(200,state(b,f,id,"activations",0).statusCode());
            assertEquals(200,state(b,f,id,"activations",1).statusCode());assertEquals(1,events(f,"m1.sources.enable"));
            assertEquals(409,state(b,f,id,"deactivations",0).statusCode());assertEquals(200,state(b,f,id,"deactivations",1).statusCode());
            assertEquals(200,state(b,f,id,"retirements",2).statusCode());assertEquals(200,state(b,f,id,"retirements",3).statusCode());
            assertEquals(409,state(b,f,id,"activations",3).statusCode());assertEquals(409,write(b,"PUT",ruta(f)+"/"+id,edit("No",3,CONFIG)).statusCode());
            assertEquals("retired",data(b.get(ruta(f)+"/"+id)).get("status"));assertEquals(1,count(f));assertEquals(1,events(f,"m1.sources.retire"));
            assertEquals(403,write(b,"DELETE",ruta(f)+"/"+id,"{}").statusCode());
        }
    }
    @Test void editarUsaRevisionYConfigSoloAntesDeUsoEnEstadoDeshabilitado()throws Exception{
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f)){
            UUID id=crear(b,f,"Editable");var next=Map.of("host","otro.example.test","port","5433","database","otra");
            assertEquals(200,write(b,"PUT",ruta(f)+"/"+id,edit("Nueva",0,next)).statusCode());
            assertEquals(409,write(b,"PUT",ruta(f)+"/"+id,edit("Desactualizada",0,CONFIG)).statusCode());
            assertEquals(200,write(b,"PUT",ruta(f)+"/"+id,edit("Nueva",1,next)).statusCode());assertEquals(1,events(f,"m1.sources.update"));
            assertEquals(200,state(b,f,id,"activations",1).statusCode());assertEquals(409,write(b,"PUT",ruta(f)+"/"+id,edit("No",2,CONFIG)).statusCode());
            assertEquals(200,write(b,"PUT",ruta(f)+"/"+id,edit("Renombrada",2,next)).statusCode());
        }
    }
    @Test void metadatosPublicadosYCredencialVinculadaProtegenDestinoSinPerderHistorial()throws Exception{
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f)){
            UUID id=crear(b,f,"Con activos"),asset=UUID.randomUUID();state(b,f,id,"activations",0);
            new org.ticfixtures.RecursosPersistidos(repo).activo(f.project(),id,asset,f.user());state(b,f,id,"deactivations",1);
            var changed=Map.of("host","nuevo.example.test","port","5432","database","otra");
            assertEquals(409,write(b,"PUT",ruta(f)+"/"+id,edit("No",2,changed)).statusCode());
            assertEquals(200,state(b,f,id,"retirements",2).statusCode());
            assertEquals(200,b.get("/api/v1/projects/"+f.project()+"/assets/"+asset).statusCode());
            UUID other=crear(b,f,"Con referencia");jdbc.sql("UPDATE catalogo.fuente SET credential_ref='NO_GUARDAR_ESTE_SECRETO' WHERE id=:id").param("id",other).update();
            assertEquals(409,write(b,"PUT",ruta(f)+"/"+other,edit("No",0,changed)).statusCode());
            assertEquals(200,write(b,"PUT",ruta(f)+"/"+other,edit("Nombre nuevo",0,CONFIG)).statusCode());
            assertFalse(b.get(ruta(f)+"/"+other).body().contains("credential_ref"));
        }
    }
    @Test void listadosFiltranAntesDePaginarYUnAlcanceNoAsciende()throws Exception{
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f)){
            UUID first=crear(b,f,"Permitida"),other=crear(b,f,"Oculta");scope(f,"SOURCE",first);
            var r=b.get(ruta(f)+"?page_size=1");assertEquals(200,r.statusCode());assertEquals(1,rows(r).size());assertEquals(first.toString(),rows(r).getFirst().get("id"));assertEquals(false,page(r).get("has_next"));
            assertFalse(r.body().contains("configuration"));assertEquals(404,b.get(ruta(f)+"/"+other).statusCode());
            assertEquals(404,write(b,"POST",ruta(f),alta("No debe crear")).statusCode());
            state(b,f,first,"activations",0);UUID asset=UUID.randomUUID();new org.ticfixtures.RecursosPersistidos(repo).activo(f.project(),first,asset,f.user());scope(f,"ASSET",asset);
            assertEquals(0,rows(b.get(ruta(f))).size());assertEquals(404,b.get(ruta(f)+"/"+first).statusCode());assertEquals(2,count(f));
        }
    }
    @Test void paginacionBusquedaLiteralYFiltroDeEstadoSonEstables()throws Exception{
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f)){
            UUID first=crear(b,f,"Ventas%_2026");crear(b,f,"VentasXQ2026");
            var p1=b.get(ruta(f)+"?page_size=1");assertEquals(true,page(p1).get("has_next"));
            var p2=b.get(ruta(f)+"?page_size=1&page=2");assertEquals(false,page(p2).get("has_next"));assertNotEquals(rows(p1).getFirst().get("id"),rows(p2).getFirst().get("id"));
            var literal=b.get(ruta(f)+"?q=%25_");assertEquals(1,rows(literal).size());assertEquals(first.toString(),rows(literal).getFirst().get("id"));
            assertEquals(0,rows(b.get(ruta(f)+"?status=enabled")).size());
            for(String query:List.of("page=0","page_size=101","status=active","page_size=1&page_size=2","actor=otro","q="))assertEquals(422,b.get(ruta(f)+"?"+query).statusCode());
        }
    }
    @Test void permisosSeparadosYRevocacionAfectanLaMismaSesion()throws Exception{
        F f=fixture("GESTOR_CATALOGO"),other=fixture("ANALISTA_CALIDAD");try(var b=sesion(f);var q=sesion(other)){
            UUID id=crear(b,f,"Permisos");assertEquals(403,write(q,"POST",ruta(other),alta("No")).statusCode());
            assertEquals(404,q.get(ruta(f)+"/"+id).statusCode());
            String cookie=b.cookie();jdbc.sql("UPDATE autorizacion.asignacion_rol SET status='inactive',revoked_at=now() WHERE id=:id").param("id",f.assignment()).update();
            assertEquals(403,b.get(ruta(f)+"/"+id).statusCode());assertEquals(cookie,b.cookie());assertEquals(403,write(b,"PUT",ruta(f)+"/"+id,edit("No",0,CONFIG)).statusCode());
            assertEquals(0,events(f,"m1.sources.update"));
        }
    }
    @Test void administradorNoHeredaAccesoFuncional()throws Exception{
        F f=fixture("ADMIN_SISTEMA");jdbc.sql("INSERT INTO autorizacion.asignacion_rol(id,user_id,role_id,scope_type,assigned_by) SELECT :id,:user,id,'PLATFORM',:user FROM autorizacion.rol WHERE code='ADMIN_SISTEMA'").param("id",UUID.randomUUID()).param("user",f.user()).update();
        try(var b=sesion(f)){assertEquals(403,write(b,"POST",ruta(f),alta("No")).statusCode());assertEquals(403,b.get(ruta(f)).statusCode());}
    }
    @Test void archivoMantieneLecturaPeroProhibeEscriturasYDesactivarEmpresaRetiraLectura()throws Exception{
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f)){
            UUID id=crear(b,f,"Histórica");jdbc.sql("UPDATE contexto.proyecto SET status='archived' WHERE id=:id").param("id",f.project()).update();
            assertEquals(200,b.get(ruta(f)+"/"+id).statusCode());assertEquals(1,rows(b.get(ruta(f))).size());
            assertEquals(404,state(b,f,id,"activations",0).statusCode());assertEquals(404,write(b,"POST",ruta(f),alta("No")).statusCode());
            jdbc.sql("UPDATE contexto.organizacion SET status='inactive' WHERE id=:id").param("id",f.org()).update();assertEquals(404,b.get(ruta(f)+"/"+id).statusCode());
        }
    }
    @Test void rechazaCredencialesActorEstadosYTiposAjenosSinPersistirlos()throws Exception{
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f)){
            for(String extra:List.of("password","credential_ref","actor_id","status","id")){
                var value=new LinkedHashMap<String,Object>(Map.of("name","Inválida","type","postgresql","configuration",CONFIG,"reason","Prueba"));value.put(extra,"NO_GUARDAR_ESTE_SECRETO");
                assertEquals(422,write(b,"POST",ruta(f),json.writeValueAsString(value)).statusCode());
            }
            for(String type:List.of("csv","json","rest","POSTGRESQL"))assertEquals(422,write(b,"POST",ruta(f),alta("Tipo").replace("postgresql",type)).statusCode());
            for(String raw:List.of("{}","null","[]","{invalido"))assertEquals(422,write(b,"POST",ruta(f),raw).statusCode());
            var bad=new HashMap<>(CONFIG);bad.put("password","NO_GUARDAR_ESTE_SECRETO");
            assertEquals(422,write(b,"POST",ruta(f),json.writeValueAsString(Map.of("name","No","type","postgresql","configuration",bad,"reason","Prueba"))).statusCode());
            assertEquals(0,count(f));assertEquals(0,events(f,"m1.sources.create"));
            UUID id=crear(b,f,"Revisión");assertEquals(422,write(b,"PUT",ruta(f)+"/"+id,json.writeValueAsString(Map.of("name","No","configuration",CONFIG,"reason","Sin revisión"))).statusCode());
        }
    }
    @Test void registraMysqlPorHttpYSuDescubrimientoLlegaAlCasoDeUso()throws Exception{
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f)){
            var r=write(b,"POST",ruta(f),alta("Tienda").replace("postgresql","mysql").replace("5432","3306"));assertEquals(201,r.statusCode(),r.body());
            var id=UUID.fromString((String)data(r).get("id"));assertEquals("mysql",data(b.get(ruta(f)+"/"+id)).get("type"));
            assertEquals(422,write(b,"POST",ruta(f)+"/"+id+"/mysql-discoveries","{\"expected_revision\":0}").statusCode());
        }
    }
    @Test void validaDestinoSinConectarseNiAceptarUrlsOCamposLibres()throws Exception{
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f)){
            for(var config:List.of(Map.of("host","user@host","port","5432","database","db"),Map.of("host","host","port","65536","database","db"),Map.of("host","host","port","-1","database","db"),Map.of("host","https://host","port","5432","database","db"))){
                assertEquals(422,write(b,"POST",ruta(f),json.writeValueAsString(Map.of("name","No","type","postgresql","configuration",config,"reason","Prueba"))).statusCode());
            }assertEquals(0,count(f));
        }
    }
    @Test void sesionCsrfYMetodosVecinosSiguenCerrados()throws Exception{
        F f=fixture("GESTOR_CATALOGO");try(var anonymous=new Browser();var b=sesion(f)){
            assertEquals(401,anonymous.get(ruta(f)).statusCode());assertEquals(403,anonymous.request("POST",ruta(f),alta("No"),"application/json",Map.of()).statusCode());
            assertEquals(401,write(anonymous,"POST",ruta(f),alta("No")).statusCode());
            assertEquals(403,b.request("POST",ruta(f),alta("No"),"application/json",Map.of()).statusCode());
            var token=b.csrf();
            for(String type:List.of("text/plain","application/x-www-form-urlencoded"))
                assertEquals(415,b.request("POST",ruta(f),alta("No"),type,Map.of((String)token.get("header_name"),(String)token.get("token"))).statusCode());
            assertEquals(403,b.get(ruta(f)+"/"+UUID.randomUUID()+"/extra").statusCode());assertEquals(0,count(f));
        }
    }
    @Test void jsonEsAcotadoSinDuplicadosCoercionesNiContenidoAdicional()throws Exception{
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f)){
            assertEquals(422,write(b,"POST",ruta(f),"{\"name\":\"Duplicado\","+alta("Primera").substring(1)).statusCode());
            assertEquals(422,write(b,"POST",ruta(f),alta("No")+" {}").statusCode());
            assertEquals(413,write(b,"POST",ruta(f),"{\"name\":\""+"a".repeat(17000)+"\"}").statusCode());
            var number=new LinkedHashMap<String,Object>(CONFIG);number.put("port",5432);
            assertEquals(422,write(b,"POST",ruta(f),json.writeValueAsString(Map.of("name","No","type","postgresql","configuration",number,"reason","Prueba"))).statusCode());
            UUID id=crear(b,f,"Tipos exactos");
            assertEquals(422,write(b,"PUT",ruta(f)+"/"+id,edit("No",0,CONFIG).replace("\"expected_revision\":0","\"expected_revision\":0.5")).statusCode());
            assertEquals(1,count(f));assertEquals(0,events(f,"m1.sources.update"));
        }
    }
    @Test void dosEdicionesConcurrentesConMismaRevisionSoloAplicanUna()throws Exception{
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f);var pool=Executors.newFixedThreadPool(2)){
            UUID id=crear(b,f,"Concurrente");var t=b.csrf();var h=Map.of((String)t.get("header_name"),(String)t.get("token"));var start=new CountDownLatch(1);
            var a=pool.submit(()->{start.await();return b.request("PUT",ruta(f)+"/"+id,edit("Primera",0,CONFIG),"application/json",h).statusCode();});
            var c=pool.submit(()->{start.await();return b.request("PUT",ruta(f)+"/"+id,edit("Segunda",0,CONFIG),"application/json",h).statusCode();});
            start.countDown();var codes=new ArrayList<>(List.of(a.get(15,TimeUnit.SECONDS),c.get(15,TimeUnit.SECONDS)));Collections.sort(codes);assertEquals(List.of(200,409),codes);
            assertEquals(1,events(f,"m1.sources.update"));assertEquals(1,((Number)data(b.get(ruta(f)+"/"+id)).get("revision")).intValue());
        }
    }
    @Test void falloDeAuditoriaRevierteAltaYEdicionAtomicamente()throws Exception{
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f)){
            UUID id=crear(b,f,"Original");
            jdbc.sql("CREATE FUNCTION auditoria.fallo_m105() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN IF NEW.action LIKE 'm1.sources.%' THEN RAISE EXCEPTION 'prueba'; END IF; RETURN NEW; END $$").update();
            jdbc.sql("CREATE TRIGGER fallo_m105 BEFORE INSERT ON auditoria.evento FOR EACH ROW EXECUTE FUNCTION auditoria.fallo_m105()").update();
            try{
                assertEquals(503,write(b,"POST",ruta(f),alta("No guardar")).statusCode());
                assertEquals(503,write(b,"PUT",ruta(f)+"/"+id,edit("No cambiar",0,CONFIG)).statusCode());
                assertEquals(1,count(f));assertEquals("Original",data(b.get(ruta(f)+"/"+id)).get("name"));assertEquals(0,events(f,"m1.sources.update"));
            }finally{jdbc.sql("DROP TRIGGER fallo_m105 ON auditoria.evento").update();jdbc.sql("DROP FUNCTION auditoria.fallo_m105()").update();}
            assertEquals(200,write(b,"PUT",ruta(f)+"/"+id,edit("Ahora sí",0,CONFIG)).statusCode());
        }
    }
    private String base() { return "http://127.0.0.1:"+port; }
    private Map<String,Object> body(HttpResponse<String> r) { return json.readValue(r.body(),new TypeReference<Map<String,Object>>() { }); }
    @SuppressWarnings("unchecked") private Map<String,Object> data(HttpResponse<String> r) { return (Map<String,Object>)body(r).get("data"); }
    private static String form(String email,String password) { return "email="+URLEncoder.encode(email,StandardCharsets.UTF_8)+"&password="+URLEncoder.encode(password,StandardCharsets.UTF_8); }
    private HttpResponse<String> getConCookie(String cookie) throws Exception {
        try(HttpClient client=HttpClient.newHttpClient()) {
            return client.send(HttpRequest.newBuilder(URI.create(base()+"/api/v1/auth/me")).header("Cookie","TICSESSION="+cookie).GET().build(),HttpResponse.BodyHandlers.ofString());
        }
    }
    private class Browser implements AutoCloseable {
        final CookieManager cookies=new CookieManager(null,CookiePolicy.ACCEPT_ALL);
        final HttpClient client=HttpClient.newBuilder().cookieHandler(cookies).connectTimeout(Duration.ofSeconds(5)).build();
        HttpResponse<String> request(String method,String path,String value,String type,Map<String,String> headers) throws Exception {
            var builder=HttpRequest.newBuilder(URI.create(base()+path)).timeout(Duration.ofSeconds(20));
            if(type!=null) builder.header("Content-Type",type);
            headers.forEach(builder::header);
            builder.method(method,value==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(value));
            var r=client.send(builder.build(),HttpResponse.BodyHandlers.ofString());
            if(path.contains("/sources")&&!r.body().isBlank()) {
                assertFalse(r.body().contains("NO_GUARDAR_ESTE_SECRETO"));
                String clean=path.split("\\?")[0];
                String schema=r.statusCode()>=400?"Problem":method.equals("GET")?(clean.endsWith("/sources")?"SourceList":"SourceResponse"):"SourceReceipt";
                evidence.add(Map.of("schema",schema,"status",r.statusCode(),"body",body(r),"request_id_header",r.headers().firstValue("X-Request-Id").orElse("")));
            }
            return r;
        }
        HttpResponse<String> get(String path) throws Exception { return request("GET",path,null,null,Map.of()); }
        Map<String,Object> csrf() throws Exception { var r=get("/api/v1/auth/csrf"); assertEquals(200,r.statusCode()); return data(r); }
        String cookie() { return cookies.getCookieStore().getCookies().stream().filter(c->c.getName().equals("TICSESSION")).findFirst().orElseThrow().getValue(); }
        HttpResponse<String> login(String email,String password) throws Exception { return login(email,password,csrf()); }
        HttpResponse<String> login(String email,String password,Map<String,Object> token) throws Exception { return postForm("/api/v1/auth/login","email="+URLEncoder.encode(email,StandardCharsets.UTF_8)+"&password="+URLEncoder.encode(password,StandardCharsets.UTF_8),token); }
        HttpResponse<String> postForm(String path,String value,Map<String,Object> token) throws Exception { return request("POST",path,value,"application/x-www-form-urlencoded",token==null?Map.of():Map.of((String)token.get("header_name"),(String)token.get("token"))); }
        HttpResponse<String> postJson(String path,String value,Map<String,Object> token) throws Exception { return request("POST",path,value,"application/json",Map.of((String)token.get("header_name"),(String)token.get("token"))); }
        public void close() { client.close(); }
    }
}

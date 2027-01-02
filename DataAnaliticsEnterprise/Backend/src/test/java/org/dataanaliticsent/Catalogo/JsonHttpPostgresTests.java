package org.dataanaliticsent.Catalogo;

import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import org.dataanaliticsent.Catalogo.internal.dominio.*;
import org.dataanaliticsent.Catalogo.internal.infraestructura.AlmacenJsonLocal;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

@Tag("postgres")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "server.servlet.session.cookie.secure=false","tic.auth.login-ip-limit=500"})
class JsonHttpPostgresTests {
    static final String PASSWORD="PruebaJson!2027";
    static final List<Map<String,Object>> evidence=Collections.synchronizedList(new ArrayList<>());
    @Value("${local.server.port}") int port;
    @Value("${tic.catalogo.csv.directory}") String root;
    @Autowired JdbcClient jdbc;
    @Autowired PasswordEncoder encoder;
    @Autowired ObjectMapper json;
    @MockitoSpyBean AlmacenJsonLocal almacen;
    @AfterAll static void evidencia()throws Exception {
        var path=Path.of("target/contract-evidence/m110.json");Files.createDirectories(path.getParent());
        Files.writeString(path,new ObjectMapper().writeValueAsString(evidence),StandardCharsets.UTF_8);
    }
    static final String PEDIDOS="""
        {"pedidos":[{"id":1,"cliente":{"nombre":"NO_EXPONER_CELDA"},"items":[{"sku":"NO_EXPONER_CELDA","qty":2}]},
         {"id":2,"cliente":null,"items":[],"nota":"NO_EXPONER_CELDA"}],"total":2}
        """;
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
    private String files(F f){return "/api/v1/projects/"+f.project()+"/json-files";}
    private String sources(F f){return "/api/v1/projects/"+f.project()+"/sources";}
    private String discovery(F f,UUID source){return sources(f)+"/"+source+"/json-discoveries";}
    private Browser sesion(F f)throws Exception{var b=new Browser();assertEquals(200,b.login(f.email(),PASSWORD).statusCode());return b;}
    private HttpResponse<String> write(Browser b,String path,String body,String type)throws Exception {
        var t=b.csrf();return b.request("POST",path,body,type,Map.of((String)t.get("header_name"),(String)t.get("token")));
    }
    private UUID upload(Browser b,F f,String content)throws Exception {
        var r=write(b,files(f)+"?records_pointer=%2Fpedidos",content,"application/json; charset=utf-8");assertEquals(201,r.statusCode(),r.body());
        return UUID.fromString((String)data(r).get("id"));
    }
    private String alta(UUID file,String pointer){return json.writeValueAsString(Map.of("name","JSON de prueba","type","json","reason","Registrar archivo","configuration",Map.of("file_ref",file.toString(),"records_pointer",pointer)));}
    private UUID source(Browser b,F f,UUID file)throws Exception {
        var r=write(b,sources(f),alta(file,"/pedidos"),"application/json");assertEquals(201,r.statusCode(),r.body());return UUID.fromString((String)data(r).get("id"));
    }
    private void enable(Browser b,F f,UUID source)throws Exception {
        var r=write(b,sources(f)+"/"+source+"/activations","{\"expected_revision\":0,\"reason\":\"Probar JSON\"}","application/json");assertEquals(200,r.statusCode(),r.body());
    }
    private UUID ready(Browser b,F f)throws Exception {var file=upload(b,f,PEDIDOS);var s=source(b,f,file);enable(b,f,s);return s;}
    private HttpResponse<String> discover(Browser b,F f,UUID source,long rev)throws Exception {return write(b,discovery(f,source),"{\"expected_revision\":"+rev+"}","application/json");}
    private long count(F f,String table){return jdbc.sql("SELECT count(*) FROM "+table+" WHERE project_id=:project").param("project",f.project()).query(Long.class).single();}
    private long disk()throws Exception{try(var paths=Files.list(Path.of(root))){return paths.count();}}
    private void revoke(F f){jdbc.sql("UPDATE autorizacion.asignacion_rol SET status='inactive',revoked_at=now() WHERE id=:id").param("id",f.assignment()).update();}
    private void scope(F f,UUID source){
        jdbc.sql("DELETE FROM autorizacion.alcance_asignacion WHERE role_assignment_id=:id").param("id",f.assignment()).update();
        jdbc.sql("INSERT INTO autorizacion.alcance_asignacion(id,role_assignment_id,project_id,resource_scope,source_id) VALUES(:id,:assignment,:project,'SOURCE',:source)")
            .param("id",UUID.randomUUID()).param("assignment",f.assignment()).param("project",f.project()).param("source",source).update();
    }

    private String fields(F f,Map<String,Object> d){return "/api/v1/projects/"+f.project()+"/assets/"+d.get("asset_id")+"/fields?metadata_version_id="+d.get("metadata_version_id");}
    @SuppressWarnings("unchecked") private List<Map<String,Object>> rows(HttpResponse<String> r){return (List<Map<String,Object>>)body(r).get("data");}

    @Test void cargaDescubreRutasAnidadasYRepiteConIdsEstablesSinValoresEnCatalogo()throws Exception {
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f)) {
            UUID s=ready(b,f);var first=discover(b,f,s,1);assertEquals(201,first.statusCode(),first.body());
            var a=data(first);assertEquals("created",a.get("outcome"));assertEquals(7,a.get("field_count"));assertEquals(2,a.get("sampled_records"));
            var again=data(discover(b,f,s,1));assertEquals("unchanged",again.get("outcome"));
            assertEquals(a.get("asset_id"),again.get("asset_id"));assertEquals(a.get("metadata_version_id"),again.get("metadata_version_id"));
            assertEquals(1,count(f,"catalogo.activo"));assertEquals(1,count(f,"versionado.version_recurso"));assertEquals(2,count(f,"catalogo.ejecucion_descubrimiento"));
            var detail=b.get("/api/v1/projects/"+f.project()+"/assets/"+a.get("asset_id"));assertEquals(200,detail.statusCode());
            assertEquals("json",data(detail).get("source_type"));assertEquals("inferred",data(detail).get("structure_origin"));assertEquals(1,data(detail).get("metadata_version_number"));
            assertEquals("json_collection",data(detail).get("kind"));assertFalse(detail.body().contains("NO_EXPONER_CELDA"));
            var fields=b.get(fields(f,a));assertEquals(200,fields.statusCode());assertFalse(fields.body().contains("NO_EXPONER_CELDA"));
            assertTrue(rows(fields).stream().allMatch(c->c.containsKey("keys")&&c.get("keys")==null));
            assertEquals(List.of("/id integer json:integer false","/cliente object json:object true","/cliente/nombre string json:string false","/items array json:array<object> false",
                "/items/*/sku string json:string false","/items/*/qty integer json:integer false","/nota string json:string true"),
                rows(fields).stream().map(c->c.get("path")+" "+c.get("logical_type")+" "+c.get("native_type")+" "+c.get("nullable")).toList());
            String history=jdbc.sql("SELECT state_payload::text FROM versionado.version_recurso WHERE project_id=:project").param("project",f.project()).query(String.class).single();assertFalse(history.contains("NO_EXPONER_CELDA"));
            String audit=jdbc.sql("SELECT string_agg(safe_details::text,',') FROM auditoria.evento WHERE project_id=:project").param("project",f.project()).query(String.class).single();assertFalse(audit.contains("NO_EXPONER_CELDA"));
        }
    }
    @Test void jsonNoAdmitidoInformaElMotivoSinDejarManifiestoNiArchivo()throws Exception {
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f)) {
            long before=disk();
            for(var caso:Map.of("","JSON_INVALID","{\"pedidos\":[{\"a\":\"NO_EXPONER_CELDA}","JSON_INVALID","{\"otro\":[]}","JSON_POINTER_NOT_FOUND",
                    "{\"pedidos\":[\"NO_EXPONER_CELDA\"]}","JSON_RECORDS_UNSUPPORTED","{\"pedidos\":[]}","JSON_EMPTY","{\"pedidos\":"+"[".repeat(70)+"]".repeat(70)+"}","JSON_RECORDS_UNSUPPORTED").entrySet()) {
                var r=write(b,files(f)+"?records_pointer=/pedidos",caso.getKey(),"application/json");assertEquals(422,r.statusCode());assertEquals(caso.getValue(),body(r).get("code"),caso.getKey());
            }
            var anidado=write(b,files(f),"{\"a\":".repeat(17)+"1"+"}".repeat(17),"application/json");assertEquals("JSON_LIMIT_EXCEEDED",body(anidado).get("code"));
            assertEquals(before,disk());assertEquals(0,count(f,"catalogo.archivo_json"));
        }
    }
    @Test void laRaizComoColeccionNoExigePuntero()throws Exception {
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f)) {
            var r=write(b,files(f),"[{\"id\":1}]","application/json");assertEquals(201,r.statusCode(),r.body());assertEquals("",data(r).get("records_pointer"));assertEquals("utf-8",data(r).get("encoding"));
            UUID file=UUID.fromString((String)data(r).get("id"));var source=write(b,sources(f),alta(file,""),"application/json");assertEquals(201,source.statusCode(),source.body());
            UUID s=UUID.fromString((String)data(source).get("id"));enable(b,f,s);assertEquals(201,discover(b,f,s,1).statusCode());
            assertEquals("file:"+file,jdbc.sql("SELECT origin_object_path FROM catalogo.activo WHERE project_id=:id").param("id",f.project()).query(String.class).single());
        }
    }
    @Test void soloPermiteReferenciaRegistradaEnProyectoYPunteroCorrespondiente()throws Exception {
        F f=fixture("GESTOR_CATALOGO"),other=fixture("GESTOR_CATALOGO");try(var b=sesion(f);var c=sesion(other)) {
            var file=upload(b,f,PEDIDOS);
            assertEquals(422,write(c,sources(other),alta(file,"/pedidos"),"application/json").statusCode());
            assertEquals(422,write(b,sources(f),alta(UUID.randomUUID(),"/pedidos"),"application/json").statusCode());
            assertEquals(422,write(b,sources(f),alta(file,""),"application/json").statusCode());
            assertEquals(422,write(b,sources(f),alta(file,"/pedidos").replace(file.toString(),"../../origen"),"application/json").statusCode());
            assertEquals(422,write(b,sources(f),alta(file,"/pedidos").replace("\"json\"","\"csv\""),"application/json").statusCode());
            var source=source(b,f,file);assertEquals(0,count(other,"catalogo.fuente"));
            assertEquals(409,discover(b,f,source,0).statusCode());assertEquals(409,discover(b,f,source,0).statusCode());
            assertEquals(409,write(b,sources(f)+"/"+source+"/csv-discoveries","{\"expected_revision\":0}","application/json").statusCode());
        }
    }
    @Test void alcanceSourceDescubrePeroNoAsciendeYRolesAjenosNoCargan()throws Exception {
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f)) {
            UUID s=ready(b,f),other=ready(b,f);scope(f,s);
            assertEquals(201,discover(b,f,s,1).statusCode());assertEquals(404,discover(b,f,other,1).statusCode());
            assertEquals(404,write(b,files(f),"[{\"id\":1}]","application/json").statusCode());
        }
        for(String role:List.of("ANALISTA_CALIDAD","ADMIN_SISTEMA")) {
            F g=fixture(role);try(var b=sesion(g)) {assertEquals(403,write(b,files(g),"[{\"id\":1}]","application/json").statusCode());assertEquals(0,count(g,"catalogo.archivo_json"));}
        }
    }
    @Test void proyectoArchivadoConservaLecturaPeroNoPermiteCargarNiDescubrir()throws Exception {
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f)) {
            UUID s=ready(b,f);String asset=(String)data(discover(b,f,s,1)).get("asset_id");
            jdbc.sql("UPDATE contexto.proyecto SET status='archived' WHERE id=:id").param("id",f.project()).update();
            assertEquals(404,discover(b,f,s,1).statusCode());assertEquals(404,write(b,files(f),"[{\"id\":1}]","application/json").statusCode());
            assertEquals(200,b.get("/api/v1/projects/"+f.project()+"/assets/"+asset).statusCode());
        }
    }
    @Test void sesionCsrfFormatoCuerpoExactoYTamanos()throws Exception {
        F f=fixture("GESTOR_CATALOGO");try(var anonymous=new Browser();var b=sesion(f)) {
            assertEquals(401,write(anonymous,files(f),"[{\"id\":1}]","application/json").statusCode());
            assertEquals(403,b.request("POST",files(f),"[{\"id\":1}]","application/json",Map.of()).statusCode());
            assertEquals(415,write(b,files(f),"[{\"id\":1}]","text/csv").statusCode());
            assertEquals(415,write(b,files(f),"[{\"id\":1}]","application/json; charset=iso-8859-1").statusCode());
            assertEquals(422,write(b,files(f)+"?path=otro","[{\"id\":1}]","application/json").statusCode());
            assertEquals(422,write(b,files(f)+"?records_pointer=pedidos",PEDIDOS,"application/json").statusCode());
            UUID s=ready(b,f);
            for(String value:List.of("{}","{\"expected_revision\":1,\"actor\":\"otro\"}","{\"expected_revision\":\"1\"}","{\"expected_revision\":1,\"expected_revision\":1}","{\"expected_revision\":1} {}"))
                assertEquals(422,write(b,discovery(f,s),value,"application/json").statusCode());
            assertEquals(413,write(b,files(f)," ".repeat(10485761),"application/json").statusCode());
        }
    }
    @Test void falloAuditoriaRevierteCargaYPublicacionConLimpiezaLocal()throws Exception {
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f)) {
            UUID s=ready(b,f);long before=disk();
            jdbc.sql("CREATE FUNCTION auditoria.fallo_json() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN IF NEW.action LIKE 'm1.json.%' THEN RAISE EXCEPTION 'NO_EXPONER_CELDA'; END IF; RETURN NEW; END $$").update();
            jdbc.sql("CREATE TRIGGER fallo_json BEFORE INSERT ON auditoria.evento FOR EACH ROW EXECUTE FUNCTION auditoria.fallo_json()").update();
            try {
                assertEquals(503,write(b,files(f),"[{\"id\":1}]","application/json").statusCode());assertEquals(before,disk());assertEquals(1,count(f,"catalogo.archivo_json"));
                assertEquals(503,discover(b,f,s,1).statusCode());assertEquals(0,count(f,"catalogo.activo"));assertEquals(0,count(f,"versionado.version_recurso"));assertEquals(0,count(f,"catalogo.ejecucion_descubrimiento"));
            }finally{jdbc.sql("DROP TRIGGER fallo_json ON auditoria.evento").update();jdbc.sql("DROP FUNCTION auditoria.fallo_json()").update();}
            assertEquals(201,discover(b,f,s,1).statusCode());
        }
    }
    @Test void archivoModificadoFallaSinPublicarYElManifiestoEsInmutable()throws Exception {
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f)) {
            UUID file=upload(b,f,PEDIDOS),s=source(b,f,file);enable(b,f,s);Files.writeString(Path.of(root).resolve(file+".json"),PEDIDOS.replace("\"id\":1","\"id\":9"));
            var r=discover(b,f,s,1);assertEquals(503,r.statusCode());assertEquals("JSON_INTEGRITY",body(r).get("code"));assertEquals(0,count(f,"catalogo.activo"));
            assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.sql("UPDATE catalogo.archivo_json SET field_count=1 WHERE id=:id").param("id",file).update());
        }
    }
    @Test void descubrimientosConcurrentesNoDuplicanActivoNiVersion()throws Exception {
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f);var pool=Executors.newFixedThreadPool(2)) {
            UUID s=ready(b,f);var t=b.csrf();var headers=Map.of((String)t.get("header_name"),(String)t.get("token"));
            Callable<HttpResponse<String>> task=()->b.request("POST",discovery(f,s),"{\"expected_revision\":1}","application/json",headers);
            var a=pool.submit(task);var c=pool.submit(task);var one=a.get(15,TimeUnit.SECONDS);var two=c.get(15,TimeUnit.SECONDS);
            assertEquals(Set.of("created","unchanged"),Set.of(data(one).get("outcome"),data(two).get("outcome")));
            assertEquals(1,count(f,"catalogo.activo"));assertEquals(1,count(f,"versionado.version_recurso"));
        }
    }
    @Test void cuotaSeCompruebaEnTransaccionYLimpiaArchivoNoRegistrado()throws Exception {
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f)) {
            for(int i=0;i<100;i++)jdbc.sql("INSERT INTO catalogo.archivo_json VALUES(:id,:project,:actor,1,:hash,'',1,1,true,now())")
                .param("id",UUID.randomUUID()).param("project",f.project()).param("actor",f.user()).param("hash","0".repeat(64)).update();
            long before=disk();var r=write(b,files(f),"[{\"id\":1}]","application/json");assertEquals(409,r.statusCode());assertEquals("JSON_QUOTA",body(r).get("code"));assertEquals(before,disk());
        }
    }
    @Test void revocacionOCambioDeFuenteDuranteLaLecturaDescartaElResultado()throws Exception {
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f)) {
            UUID s=ready(b,f);
            doAnswer(inv->{var result=inv.callRealMethod();jdbc.sql("UPDATE catalogo.fuente SET revision=revision+1 WHERE id=:id").param("id",s).update();return result;}).when(almacen).analizar(any());
            assertEquals(409,discover(b,f,s,1).statusCode());
            doAnswer(inv->{var result=inv.callRealMethod();revoke(f);return result;}).when(almacen).analizar(any());
            assertEquals(403,discover(b,f,s,2).statusCode());assertEquals(0,count(f,"catalogo.activo"));
        }
    }
    @Test void revocacionDuranteLaCargaEliminaElArchivo()throws Exception {
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f)) {
            long before=disk();doAnswer(inv->{var result=inv.callRealMethod();revoke(f);return result;}).when(almacen).guardar(any(),any(),any(),any(),any(),any());
            assertEquals(403,write(b,files(f),"[{\"id\":1}]","application/json").statusCode());assertEquals(before,disk());assertEquals(0,count(f,"catalogo.archivo_json"));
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
            if(path.contains("/json-files")||path.contains("/json-discoveries")) {
                String schema=r.statusCode()>=400?"Problem":path.contains("/json-files")?"FileResponse":"DiscoveryResponse";
                assertFalse(r.body().contains("NO_EXPONER_CELDA"));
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

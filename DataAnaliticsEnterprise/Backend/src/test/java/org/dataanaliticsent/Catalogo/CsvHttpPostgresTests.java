package org.dataanaliticsent.Catalogo;

import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import org.dataanaliticsent.Catalogo.internal.dominio.*;
import org.dataanaliticsent.Catalogo.internal.infraestructura.AlmacenCsvLocal;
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
class CsvHttpPostgresTests {
    static final String PASSWORD="PruebaCsv!2026";
    static final List<Map<String,Object>> evidence=Collections.synchronizedList(new ArrayList<>());
    @Value("${local.server.port}") int port;
    @Value("${tic.catalogo.csv.directory}") String csvRoot;
    @Autowired JdbcClient jdbc;
    @Autowired PasswordEncoder encoder;
    @Autowired ObjectMapper json;
    @MockitoSpyBean AlmacenCsvLocal almacen;
    @AfterAll static void evidencia()throws Exception {
        var path=Path.of("target/contract-evidence/m107.json");Files.createDirectories(path.getParent());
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
    private String files(F f){return "/api/v1/projects/"+f.project()+"/csv-files";}
    private String sources(F f){return "/api/v1/projects/"+f.project()+"/sources";}
    private String discovery(F f,UUID source){return sources(f)+"/"+source+"/csv-discoveries";}
    private Browser sesion(F f)throws Exception{var b=new Browser();assertEquals(200,b.login(f.email(),PASSWORD).statusCode());return b;}
    private HttpResponse<String> write(Browser b,String path,String body,String type)throws Exception {
        var t=b.csrf();return b.request("POST",path,body,type,Map.of((String)t.get("header_name"),(String)t.get("token")));
    }
    private UUID upload(Browser b,F f,String csv)throws Exception {
        var r=write(b,files(f),csv,"text/csv; charset=utf-8");assertEquals(201,r.statusCode(),r.body());
        return UUID.fromString((String)data(r).get("id"));
    }
    private String alta(UUID file,String delimiter){return json.writeValueAsString(Map.of("name","CSV de prueba","type","csv","reason","Registrar archivo","configuration",Map.of("file_ref",file.toString(),"encoding","utf-8","delimiter",delimiter)));}
    private UUID source(Browser b,F f,UUID file)throws Exception {
        var r=write(b,sources(f),alta(file,","),"application/json");assertEquals(201,r.statusCode(),r.body());return UUID.fromString((String)data(r).get("id"));
    }
    private void enable(Browser b,F f,UUID source)throws Exception {
        var r=write(b,sources(f)+"/"+source+"/activations","{\"expected_revision\":0,\"reason\":\"Probar CSV\"}","application/json");assertEquals(200,r.statusCode(),r.body());
    }
    private UUID ready(Browser b,F f)throws Exception {var file=upload(b,f,"id,nota\n1,NO_EXPONER_CELDA\n");var s=source(b,f,file);enable(b,f,s);return s;}
    private HttpResponse<String> discover(Browser b,F f,UUID source,long rev)throws Exception {return write(b,discovery(f,source),"{\"expected_revision\":"+rev+"}","application/json");}
    private long count(F f,String table){return jdbc.sql("SELECT count(*) FROM "+table+" WHERE project_id=:project").param("project",f.project()).query(Long.class).single();}
    private long disk()throws Exception{try(var paths=Files.list(Path.of(csvRoot))){return paths.count();}}
    private void revoke(F f){jdbc.sql("UPDATE autorizacion.asignacion_rol SET status='inactive',revoked_at=now() WHERE id=:id").param("id",f.assignment()).update();}
    private void scope(F f,UUID source){
        jdbc.sql("DELETE FROM autorizacion.alcance_asignacion WHERE role_assignment_id=:id").param("id",f.assignment()).update();
        jdbc.sql("INSERT INTO autorizacion.alcance_asignacion(id,role_assignment_id,project_id,resource_scope,source_id) VALUES(:id,:assignment,:project,'SOURCE',:source)")
            .param("id",UUID.randomUUID()).param("assignment",f.assignment()).param("project",f.project()).param("source",source).update();
    }

    @Test void cargaDescubreYRepiteConIdsEstablesSinFilasEnCatalogo()throws Exception {
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f)) {
            UUID s=ready(b,f);var first=discover(b,f,s,1);assertEquals(201,first.statusCode(),first.body());
            var a=data(first);assertEquals("created",a.get("outcome"));assertEquals(2,((Number)a.get("field_count")).intValue());
            var again=discover(b,f,s,1);assertEquals(201,again.statusCode());assertEquals("unchanged",data(again).get("outcome"));
            assertEquals(a.get("asset_id"),data(again).get("asset_id"));assertEquals(a.get("metadata_version_id"),data(again).get("metadata_version_id"));
            assertEquals(1,count(f,"catalogo.activo"));assertEquals(1,count(f,"versionado.version_recurso"));assertEquals(2,count(f,"catalogo.ejecucion_descubrimiento"));
            var detail=b.get("/api/v1/projects/"+f.project()+"/assets/"+a.get("asset_id"));assertEquals(200,detail.statusCode());assertFalse(detail.body().contains("NO_EXPONER_CELDA"));
            assertEquals("csv",data(detail).get("source_type"));assertEquals("inferred",data(detail).get("structure_origin"));
            var fields=b.get("/api/v1/projects/"+f.project()+"/assets/"+a.get("asset_id")+"/fields?metadata_version_id="+a.get("metadata_version_id"));assertEquals(200,fields.statusCode());assertTrue(fields.body().contains("integer"));assertTrue(fields.body().contains("\"keys\":null"));
            String history=jdbc.sql("SELECT state_payload::text FROM versionado.version_recurso WHERE project_id=:project").param("project",f.project()).query(String.class).single();assertFalse(history.contains("NO_EXPONER_CELDA"));
            String audit=jdbc.sql("SELECT string_agg(safe_details::text,',') FROM auditoria.evento WHERE project_id=:project").param("project",f.project()).query(String.class).single();assertFalse(audit.contains("NO_EXPONER_CELDA"));
            assertEquals(403,b.get(files(f)+"/"+UUID.randomUUID()).statusCode());
        }
    }
    @Test void csvInvalidoNoDejaManifiestoArchivoNiValoresEnRespuesta()throws Exception {
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f)) {
            long before=disk();
            for(String value:List.of("","id,id\n1,2","id,nota\n1","id\n\"NO_EXPONER_CELDA"))assertEquals(422,write(b,files(f),value,"text/csv").statusCode());
            assertEquals(before,disk());assertEquals(0,count(f,"catalogo.archivo_csv"));
        }
    }
    @Test void soloPermiteReferenciaRegistradaEnProyectoYDelimitadorCorrespondiente()throws Exception {
        F f=fixture("GESTOR_CATALOGO"),other=fixture("GESTOR_CATALOGO");try(var b=sesion(f);var c=sesion(other)) {
            var file=upload(b,f,"id\n1\n");
            assertEquals(422,write(c,sources(other),alta(file,","),"application/json").statusCode());
            assertEquals(422,write(b,sources(f),alta(UUID.randomUUID(),","),"application/json").statusCode());
            assertEquals(422,write(b,sources(f),alta(file,";"),"application/json").statusCode());
            assertEquals(422,write(b,sources(f),alta(file,",").replace(file.toString(),"../../origen"),"application/json").statusCode());
            var source=source(b,f,file);assertEquals(0,count(other,"catalogo.fuente"));
            assertEquals(409,discover(b,f,source,0).statusCode());
        }
    }
    @Test void alcanceSourceDescubrePeroNoAsciendeParaCargarNiLeerOtraFuente()throws Exception {
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f)) {
            UUID s=ready(b,f),other=ready(b,f);scope(f,s);
            assertEquals(201,discover(b,f,s,1).statusCode());assertEquals(404,discover(b,f,other,1).statusCode());
            assertEquals(404,write(b,files(f),"id\n1","text/csv").statusCode());
        }
    }
    @Test void rolesAjenosYAdministradorNoHeredanCrearNiDescubrir()throws Exception {
        for(String role:List.of("ANALISTA_CALIDAD","ADMIN_SISTEMA")) {
            F f=fixture(role);try(var b=sesion(f)) {assertEquals(403,write(b,files(f),"id\n1","text/csv").statusCode());assertEquals(0,count(f,"catalogo.archivo_csv"));}
        }
    }
    @Test void archivoConservaLecturaHistoricaPeroNoPermiteNuevasCargasNiDescubrimientos()throws Exception {
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f)) {
            UUID s=ready(b,f);var first=discover(b,f,s,1);String asset=(String)data(first).get("asset_id");
            jdbc.sql("UPDATE contexto.proyecto SET status='archived' WHERE id=:id").param("id",f.project()).update();
            assertEquals(404,discover(b,f,s,1).statusCode());assertEquals(404,write(b,files(f),"id\n1","text/csv").statusCode());
            assertEquals(200,b.get("/api/v1/projects/"+f.project()+"/assets/"+asset).statusCode());
        }
    }
    @Test void revisionYEstadosSeCompruebanAntesDeLeerArchivo()throws Exception {
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f)) {
            UUID s=ready(b,f);assertEquals(409,discover(b,f,s,0).statusCode());
            assertEquals(200,write(b,sources(f)+"/"+s+"/deactivations","{\"expected_revision\":1,\"reason\":\"Pausa\"}","application/json").statusCode());
            assertEquals(409,discover(b,f,s,2).statusCode());assertEquals(0,count(f,"catalogo.activo"));
        }
    }
    @Test void sesionCsrfFormatoJsonExactoYTamanos()throws Exception {
        F f=fixture("GESTOR_CATALOGO");try(var anonymous=new Browser();var b=sesion(f)) {
            assertEquals(401,write(anonymous,files(f),"id\n1","text/csv").statusCode());
            assertEquals(403,b.request("POST",files(f),"id\n1","text/csv",Map.of()).statusCode());
            assertEquals(415,write(b,files(f),"id\n1","application/json").statusCode());
            assertEquals(415,write(b,files(f),"id\n1","text/csv; charset=iso-8859-1").statusCode());
            assertEquals(422,write(b,files(f)+"?path=otro","id\n1","text/csv").statusCode());
            UUID s=ready(b,f);
            for(String value:List.of("{}","{\"expected_revision\":1,\"actor\":\"otro\"}","{\"expected_revision\":\"1\"}","{\"expected_revision\":1,\"expected_revision\":1}","{\"expected_revision\":1} {}"))
                assertEquals(422,write(b,discovery(f,s),value,"application/json").statusCode());
            assertEquals(413,write(b,files(f),"x".repeat(10485761),"text/csv").statusCode());
        }
    }
    @Test void falloAuditoriaRevierteUploadYPublicacionConLimpiezaLocal()throws Exception {
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f)) {
            UUID s=ready(b,f);long before=disk();
            jdbc.sql("CREATE FUNCTION auditoria.fallo_csv() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN IF NEW.action LIKE 'm1.csv.%' THEN RAISE EXCEPTION 'NO_EXPONER_CELDA'; END IF; RETURN NEW; END $$").update();
            jdbc.sql("CREATE TRIGGER fallo_csv BEFORE INSERT ON auditoria.evento FOR EACH ROW EXECUTE FUNCTION auditoria.fallo_csv()").update();
            try {
                assertEquals(503,write(b,files(f),"id\n1","text/csv").statusCode());assertEquals(before,disk());assertEquals(1,count(f,"catalogo.archivo_csv"));
                assertEquals(503,discover(b,f,s,1).statusCode());assertEquals(0,count(f,"catalogo.activo"));assertEquals(0,count(f,"versionado.version_recurso"));assertEquals(0,count(f,"catalogo.ejecucion_descubrimiento"));
            }finally{jdbc.sql("DROP TRIGGER fallo_csv ON auditoria.evento").update();jdbc.sql("DROP FUNCTION auditoria.fallo_csv()").update();}
            assertEquals(201,discover(b,f,s,1).statusCode());
        }
    }
    @Test void integridadDelArchivoModificadoFallaSinPublicar()throws Exception {
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f)) {
            UUID file=upload(b,f,"id\n1\n"),s=source(b,f,file);enable(b,f,s);Files.writeString(Path.of(csvRoot).resolve(file+".csv"),"id\n2\n");
            var r=discover(b,f,s,1);assertEquals(503,r.statusCode());assertTrue(r.body().contains("CSV_INTEGRITY"));assertEquals(0,count(f,"catalogo.activo"));
        }
    }
    @Test void descubrimientosConcurrentesNoDuplicanActivoNiVersion()throws Exception {
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f);var pool=Executors.newFixedThreadPool(2)) {
            UUID s=ready(b,f);var t=b.csrf();var headers=Map.of((String)t.get("header_name"),(String)t.get("token"));
            Callable<HttpResponse<String>> task=()->b.request("POST",discovery(f,s),"{\"expected_revision\":1}","application/json",headers);
            var a=pool.submit(task);var c=pool.submit(task);var one=a.get(15,TimeUnit.SECONDS);var two=c.get(15,TimeUnit.SECONDS);
            assertEquals(201,one.statusCode());assertEquals(201,two.statusCode());assertEquals(Set.of("created","unchanged"),Set.of(data(one).get("outcome"),data(two).get("outcome")));
            assertEquals(1,count(f,"catalogo.activo"));assertEquals(1,count(f,"versionado.version_recurso"));
        }
    }
    @Test void cuotaSeCompruebaEnTransaccionYLimpiaArchivoNoRegistrado()throws Exception {
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f)) {
            for(int i=0;i<100;i++)jdbc.sql("INSERT INTO catalogo.archivo_csv VALUES(:id,:project,:actor,1,:hash,',',1,0,true,now())")
                .param("id",UUID.randomUUID()).param("project",f.project()).param("actor",f.user()).param("hash","0".repeat(64)).update();
            long before=disk();var r=write(b,files(f),"id\n1","text/csv");assertEquals(409,r.statusCode());assertTrue(r.body().contains("CSV_QUOTA"));assertEquals(before,disk());
        }
    }
    @Test void revocacionDuranteLecturaDescartaResultado()throws Exception {
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f)) {
            UUID s=ready(b,f);doAnswer(inv->{var result=inv.callRealMethod();revoke(f);return result;}).when(almacen).analizar(any());
            assertEquals(403,discover(b,f,s,1).statusCode());assertEquals(0,count(f,"catalogo.activo"));
        }
    }
    @Test void cambioDeFuenteDuranteLecturaDescartaResultado()throws Exception {
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f)) {
            UUID s=ready(b,f);doAnswer(inv->{var result=inv.callRealMethod();jdbc.sql("UPDATE catalogo.fuente SET revision=revision+1 WHERE id=:id").param("id",s).update();return result;}).when(almacen).analizar(any());
            assertEquals(409,discover(b,f,s,1).statusCode());assertEquals(0,count(f,"catalogo.activo"));
        }
    }
    @Test void revocacionDuranteCargaEliminaArchivoYNoCreaManifiesto()throws Exception {
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f)) {
            long before=disk();doAnswer(inv->{var result=inv.callRealMethod();revoke(f);return result;}).when(almacen).guardar(any(),any(),any(),any(),any(),any());
            assertEquals(403,write(b,files(f),"id\n1","text/csv").statusCode());assertEquals(before,disk());assertEquals(0,count(f,"catalogo.archivo_csv"));
        }
    }
    @Test void muestraTruncadaSeReportaSinPretenderTiposDelResto()throws Exception {
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f)) {
            UUID file=upload(b,f,"id\n"+"1\n".repeat(1000)+"texto\n"),s=source(b,f,file);enable(b,f,s);
            var r=discover(b,f,s,1);assertEquals(201,r.statusCode());assertEquals(false,data(r).get("sample_complete"));assertEquals(1000,((Number)data(r).get("sampled_rows")).intValue());
            assertEquals("integer",jdbc.sql("SELECT logical_type FROM catalogo.campo WHERE project_id=:id").param("id",f.project()).query(String.class).single());
            assertTrue(jdbc.sql("SELECT nullable IS NULL FROM catalogo.campo WHERE project_id=:id").param("id",f.project()).query(Boolean.class).single().booleanValue());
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
            if(path.contains("/csv-files")||path.contains("/csv-discoveries")) {
                String schema=r.statusCode()>=400?"Problem":path.contains("/csv-files")?"FileResponse":"DiscoveryResponse";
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

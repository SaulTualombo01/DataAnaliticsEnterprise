package org.dataanaliticsent.Catalogo;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.dataanaliticsent.TroncoComun.secretos.*;
import org.dataanaliticsent.TroncoComun.secretos.internal.dominio.CifradorSecretos;
import org.dataanaliticsent.Catalogo.internal.infraestructura.AccesoPostgresProtegido;
import org.dataanaliticsent.Catalogo.internal.dominio.*;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@Tag("postgres")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={
    "server.servlet.session.cookie.secure=false","tic.auth.login-ip-limit=500"})
class ConexionFuentesHttpPostgresTests {
    static final String PASSWORD="PruebaConexion!2026";
    static final List<Map<String,Object>> evidence=Collections.synchronizedList(new ArrayList<>());
    @Value("${local.server.port}") int port;
    @Autowired JdbcClient jdbc;
    @Autowired PasswordEncoder encoder;
    @Autowired ObjectMapper json;
    @Autowired UserDetailsService usuarios;
    @Autowired DescubrimientoPostgresApi discovery;
    @Autowired RepositorioCatalogo repo;
    @Autowired AccesoPostgresProtegido acceso;
    @MockitoSpyBean CifradorSecretos cifrador;
    @AfterEach void resetear(){SecurityContextHolder.clearContext();reset(cifrador);}
    @AfterAll static void evidencia()throws Exception{
        var path=Path.of("target/contract-evidence/m106.json");Files.createDirectories(path.getParent());Files.writeString(path,new ObjectMapper().writeValueAsString(evidence),StandardCharsets.UTF_8);
    }
    private static String env(String n){String v=System.getenv(n);assertNotNull(v,"Usar tools/verificar_postgres.py");return v;}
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
    private HttpResponse<String> write(Browser b,String method,String path,String value)throws Exception{var t=b.csrf();return b.request(method,path,value,"application/json",Map.of((String)t.get("header_name"),(String)t.get("token")));}
    private UUID crear(Browser b,F f,boolean permitido)throws Exception{
        var config=Map.of("host",env("TIC_SOURCE_FIXTURE_HOST"),"port",env("TIC_SOURCE_FIXTURE_PORT"),"database",permitido?env("TIC_SOURCE_FIXTURE_DATABASE"):"postgres","sslmode","disable");
        var r=write(b,"POST",ruta(f),json.writeValueAsString(Map.of("name","Origen cifrado","type","postgresql","configuration",config,"reason","Prueba")));
        assertEquals(201,r.statusCode());return UUID.fromString((String)data(r).get("id"));
    }
    private String material(long sr,Long cr,String password,String reason){
        var m=new LinkedHashMap<String,Object>();m.put("expected_revision",sr);m.put("expected_credential_revision",cr);m.put("username",env("TIC_SOURCE_FIXTURE_USER"));m.put("password",password);m.put("reason",reason);return json.writeValueAsString(m);
    }
    private HttpResponse<String> guardar(Browser b,F f,UUID s,long sr,Long cr,String password)throws Exception{return write(b,"PUT",ruta(f)+"/"+s+"/credentials",material(sr,cr,password,"Material sintético"));}
    private HttpResponse<String> state(Browser b,F f,UUID s,String op,long sr,Long cr)throws Exception{
        var m=new LinkedHashMap<String,Object>();m.put("expected_revision",sr);m.put("reason","Transición");if(cr!=null)m.put("expected_credential_revision",cr);
        return write(b,"POST",ruta(f)+"/"+s+"/"+op,json.writeValueAsString(m));
    }
    private UUID conectado(Browser b,F f)throws Exception{UUID id=crear(b,f,true);assertEquals(200,guardar(b,f,id,0,null,env("TIC_SOURCE_FIXTURE_PASSWORD")).statusCode());assertEquals(200,state(b,f,id,"activations",1,null).statusCode());return id;}
    private HttpResponse<String> probar(Browser b,F f,UUID s,long sr)throws Exception{return write(b,"POST",ruta(f)+"/"+s+"/connection-tests",json.writeValueAsString(Map.of("expected_revision",sr)));}
    private long count(F f,String table){return jdbc.sql("SELECT count(*) FROM "+table+" WHERE project_id=:p").param("p",f.project()).query(Long.class).single();}
    private <T>T como(F f,java.util.function.Supplier<T> action){
        var context=SecurityContextHolder.createEmptyContext();context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(usuarios.loadUserByUsername(f.email()),null,List.of()));SecurityContextHolder.setContext(context);
        try{return action.get();}finally{SecurityContextHolder.clearContext();}
    }
    @Test void guardaCifradoYNoFiltraMaterialEnRespuestasConfiguracionNiAuditoria()throws Exception{
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f)){
            UUID s=crear(b,f,true);assertEquals(false,data(b.get(ruta(f)+"/"+s+"/credentials")).get("configured"));
            var r=write(b,"PUT",ruta(f)+"/"+s+"/credentials",material(0,null,env("TIC_SOURCE_FIXTURE_PASSWORD"),env("TIC_SOURCE_FIXTURE_PASSWORD")));
            assertEquals(200,r.statusCode());assertEquals("active",data(r).get("status"));assertEquals(1,((Number)data(r).get("source_revision")).intValue());
            String ref=jdbc.sql("SELECT credential_ref FROM catalogo.fuente WHERE id=:id").param("id",s).query(String.class).single();UUID.fromString(ref);assertFalse(r.body().contains(ref));
            byte[] cipher=jdbc.sql("SELECT ciphertext FROM secretos.referencia WHERE source_id=:id").param("id",s).query(byte[].class).single();assertTrue(cipher.length>16);assertFalse(new String(cipher,StandardCharsets.UTF_8).contains(env("TIC_SOURCE_FIXTURE_PASSWORD")));
            String events=jdbc.sql("SELECT coalesce(jsonb_agg(safe_details)::text,'[]') FROM auditoria.evento WHERE project_id=:p").param("p",f.project()).query(String.class).single();assertFalse(events.contains(env("TIC_SOURCE_FIXTURE_PASSWORD")));assertFalse(events.contains(env("TIC_SOURCE_FIXTURE_USER")));
            assertEquals(409,probar(b,f,s,1).statusCode());
        }
    }
    @Test void pruebaRealYDescubrimientoUsanLaReferenciaCifradaSinLeerFilasEmpresariales()throws Exception{
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f)){
            UUID s=conectado(b,f);var r=probar(b,f,s,2);assertEquals(200,r.statusCode());assertEquals("success",data(r).get("code"));
            var result=como(f,()->discovery.descubrir(new DescubrimientoPostgresApi.Solicitud(f.project(),s,List.of("m103_core"))));assertFalse(result.tables().isEmpty());
            String payload=jdbc.sql("SELECT jsonb_agg(state_payload)::text FROM versionado.version_recurso WHERE project_id=:p").param("p",f.project()).query(String.class).single();assertFalse(payload.contains("NEVER_COPY_ROW_7"));assertFalse(payload.contains(env("TIC_SOURCE_FIXTURE_PASSWORD")));
            assertEquals(1,jdbc.sql("SELECT count(*) FROM auditoria.evento WHERE resource_id=:s AND action='m1.sources.connection.test' AND outcome='SUCCESS'").param("s",s).query(Long.class).single());
        }
    }
    @Test void rotarConDobleRevisionCambiaLaConexionYLosErroresDelDriverSonSeguros()throws Exception{
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f)){
            UUID s=conectado(b,f);assertEquals(409,guardar(b,f,s,1,1L,"incorrecta-sintetica").statusCode());
            assertEquals(200,guardar(b,f,s,2,1L,"incorrecta-sintetica").statusCode());
            var r=probar(b,f,s,3);assertEquals(200,r.statusCode());assertEquals("authentication_failed",data(r).get("code"));assertFalse(r.body().contains("incorrecta-sintetica"));assertFalse(r.body().contains("jdbc:"));
            assertEquals(200,guardar(b,f,s,3,2L,env("TIC_SOURCE_FIXTURE_PASSWORD")).statusCode());assertEquals("success",data(probar(b,f,s,4)).get("code"));
        }
    }
    @Test void deshabilitarRetirarYCrearOtraReferenciaConservaHistorialYBorraCipherRetirado()throws Exception{
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f)){
            UUID s=conectado(b,f);assertEquals(200,state(b,f,s,"credentials/deactivations",2,1L).statusCode());assertEquals(409,probar(b,f,s,3).statusCode());
            assertEquals(200,guardar(b,f,s,3,2L,env("TIC_SOURCE_FIXTURE_PASSWORD")).statusCode());
            assertEquals(200,state(b,f,s,"credentials/retirements",4,3L).statusCode());
            assertEquals(false,data(b.get(ruta(f)+"/"+s+"/credentials")).get("configured"));
            assertEquals(0,jdbc.sql("SELECT count(*) FROM secretos.referencia WHERE source_id=:s AND ciphertext IS NOT NULL").param("s",s).query(Long.class).single());
            assertEquals(200,guardar(b,f,s,5,null,env("TIC_SOURCE_FIXTURE_PASSWORD")).statusCode());assertEquals(2,count(f,"secretos.referencia"));assertEquals("success",data(probar(b,f,s,6)).get("code"));
        }
    }
    @Test void destinoNoAutorizadoNoGuardaNiAbreCredencialesYNuncaHayFallbackLegacy()throws Exception{
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f)){
            UUID s=crear(b,f,false);assertEquals(422,guardar(b,f,s,0,null,env("TIC_SOURCE_FIXTURE_PASSWORD")).statusCode());assertEquals(0,count(f,"secretos.referencia"));
            UUID legacy=crear(b,f,true);jdbc.sql("UPDATE catalogo.fuente SET credential_ref='fixture',status='enabled' WHERE id=:id").param("id",legacy).update();
            assertEquals(409,probar(b,f,legacy,0).statusCode());assertEquals(false,data(b.get(ruta(f)+"/"+legacy+"/credentials")).get("configured"));
            assertEquals(200,guardar(b,f,legacy,0,null,env("TIC_SOURCE_FIXTURE_PASSWORD")).statusCode());assertEquals("success",data(probar(b,f,legacy,1)).get("code"));
        }
    }
    @Test void falloDeAuditoriaDeVinculoRevierteReferenciaYFuenteEnLaMismaTransaccion()throws Exception{
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f)){
            UUID s=crear(b,f,true);jdbc.sql("CREATE FUNCTION auditoria.fallo_m106() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN IF NEW.action='m1.sources.credentials.write' THEN RAISE EXCEPTION 'prueba'; END IF; RETURN NEW; END $$").update();
            jdbc.sql("CREATE TRIGGER fallo_m106 BEFORE INSERT ON auditoria.evento FOR EACH ROW EXECUTE FUNCTION auditoria.fallo_m106()").update();
            try{assertEquals(503,guardar(b,f,s,0,null,env("TIC_SOURCE_FIXTURE_PASSWORD")).statusCode());assertEquals(0,count(f,"secretos.referencia"));assertTrue(jdbc.sql("SELECT credential_ref IS NULL FROM catalogo.fuente WHERE id=:id").param("id",s).query(Boolean.class).single());
                assertEquals(0,jdbc.sql("SELECT count(*) FROM auditoria.evento WHERE project_id=:p AND action='tc.secrets.register'").param("p",f.project()).query(Long.class).single());
            }finally{jdbc.sql("DROP TRIGGER fallo_m106 ON auditoria.evento").update();jdbc.sql("DROP FUNCTION auditoria.fallo_m106()").update();}
            assertEquals(200,guardar(b,f,s,0,null,env("TIC_SOURCE_FIXTURE_PASSWORD")).statusCode());
        }
    }
    @Test void cifradoNoDisponibleFallaCerradoSinCambios()throws Exception{
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f)){
            UUID s=crear(b,f,true);doThrow(new SecretosException(SecretosException.Codigo.CIFRADO_NO_DISPONIBLE)).when(cifrador).cifrar(any(),any());
            assertEquals(503,guardar(b,f,s,0,null,env("TIC_SOURCE_FIXTURE_PASSWORD")).statusCode());assertEquals(0,count(f,"secretos.referencia"));assertEquals(false,data(b.get(ruta(f)+"/"+s+"/credentials")).get("configured"));
        }
    }
    @Test void conectarOcurreSinTransaccionDePlataformaYEnModoSoloLectura()throws Exception{
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f)){
            UUID s=conectado(b,f);var source=repo.buscarFuente(f.project(),s).orElseThrow();
            boolean ok=como(f,()->acceso.ejecutar(source,SecretosApi.Uso.PROBAR_CONEXION,c->{
                assertFalse(TransactionSynchronizationManager.isActualTransactionActive());assertTrue(c.isReadOnly());
                try(var st=c.createStatement();var rs=st.executeQuery("SHOW transaction_read_only")){assertTrue(rs.next());assertEquals("on",rs.getString(1));}return true;
            }));assertTrue(ok);
        }
    }
    @Test void revocacionDuranteCallbackDescartaResultadoYNoExponeMaterial()throws Exception{
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f)){
            UUID s=conectado(b,f);var source=repo.buscarFuente(f.project(),s).orElseThrow();
            assertThrows(org.dataanaliticsent.TroncoComun.autorizacion.AccesoDenegadoException.class,()->como(f,()->acceso.ejecutar(source,SecretosApi.Uso.PROBAR_CONEXION,c->{
                jdbc.sql("UPDATE autorizacion.asignacion_rol SET status='inactive',revoked_at=now() WHERE id=:id").param("id",f.assignment()).update();return true;
            })));
            assertEquals(403,probar(b,f,s,2).statusCode());
        }
    }
    @Test void permisosDeLeerCredencialesGuardarYProbarSonIndependientes()throws Exception{
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f)){
            UUID s=conectado(b,f);String code="m1.sources.read";
            jdbc.sql("DELETE FROM autorizacion.rol_permiso WHERE role_id=(SELECT id FROM autorizacion.rol WHERE code='GESTOR_CATALOGO') AND permission_id=(SELECT id FROM autorizacion.permiso WHERE code=:code)").param("code",code).update();
            try{assertEquals(403,b.get(ruta(f)+"/"+s+"/credentials").statusCode());assertEquals(200,guardar(b,f,s,2,1L,env("TIC_SOURCE_FIXTURE_PASSWORD")).statusCode());assertEquals("success",data(probar(b,f,s,3)).get("code"));}
            finally{jdbc.sql("INSERT INTO autorizacion.rol_permiso(role_id,permission_id) SELECT r.id,p.id FROM autorizacion.rol r CROSS JOIN autorizacion.permiso p WHERE r.code='GESTOR_CATALOGO' AND p.code=:code").param("code",code).update();}
        }
    }
    @Test void sesionCsrfProyectoArchivoYCamposLibresSeValidan()throws Exception{
        F f=fixture("GESTOR_CATALOGO"),other=fixture("ANALISTA_CALIDAD");try(var b=sesion(f);var q=sesion(other);var a=new Browser()){
            UUID s=conectado(b,f);assertEquals(401,a.get(ruta(f)+"/"+s+"/credentials").statusCode());
            assertEquals(403,b.request("PUT",ruta(f)+"/"+s+"/credentials",material(2,1L,"sintetica","Prueba"),"application/json",Map.of()).statusCode());
            assertEquals(404,q.get(ruta(f)+"/"+s+"/credentials").statusCode());assertEquals(404,probar(q,f,s,2).statusCode());
            assertEquals(422,write(b,"POST",ruta(f)+"/"+s+"/connection-tests","{\"expected_revision\":2,\"host\":\"127.0.0.1\"}").statusCode());
            jdbc.sql("UPDATE contexto.proyecto SET status='archived' WHERE id=:id").param("id",f.project()).update();
            assertEquals(200,b.get(ruta(f)+"/"+s+"/credentials").statusCode());assertEquals(404,probar(b,f,s,2).statusCode());assertEquals(404,guardar(b,f,s,2,1L,"sintetica").statusCode());
        }
    }
    @Test void cambioDeFuenteDuranteIoDescartaElResultado()throws Exception{
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f)){
            UUID s=conectado(b,f);var source=repo.buscarFuente(f.project(),s).orElseThrow();
            var e=assertThrows(ConexionFuenteException.class,()->como(f,()->acceso.ejecutar(source,SecretosApi.Uso.PROBAR_CONEXION,c->{
                jdbc.sql("UPDATE catalogo.fuente SET revision=revision+1,name='Cambio durante conexión' WHERE id=:id").param("id",s).update();return true;
            })));assertEquals(ConexionFuenteException.Codigo.CONFLICT,e.codigo());
        }
    }
    @Test void origenInaccesibleDevuelveResultadoSeguroAcotado()throws Exception{
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f)){
            var config=Map.of("host","127.0.0.1","port",env("TIC_SOURCE_UNREACHABLE_PORT"),"database",env("TIC_SOURCE_FIXTURE_DATABASE"),"sslmode","disable");
            var created=write(b,"POST",ruta(f),json.writeValueAsString(Map.of("name","Origen sin listener","type","postgresql","configuration",config,"reason","Prueba")));
            assertEquals(201,created.statusCode());UUID s=UUID.fromString((String)data(created).get("id"));
            assertEquals(200,guardar(b,f,s,0,null,env("TIC_SOURCE_FIXTURE_PASSWORD")).statusCode());state(b,f,s,"activations",1,null);
            long start=System.nanoTime();var result=probar(b,f,s,2);assertEquals(200,result.statusCode());assertEquals("origin_unavailable",data(result).get("code"));assertTrue((System.nanoTime()-start)/1_000_000<12000);
        }
    }
    @Test void verifyFullNoHaceFallbackAlServidorSinTls()throws Exception{
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f)){
            UUID plain=conectado(b,f);assertEquals("success",data(probar(b,f,plain,2)).get("code"));
            var config=Map.of("host",env("TIC_SOURCE_FIXTURE_HOST"),"port",env("TIC_SOURCE_FIXTURE_PORT"),"database",env("TIC_SOURCE_FIXTURE_DATABASE"));
            var created=write(b,"POST",ruta(f),json.writeValueAsString(Map.of("name","TLS obligatorio","type","postgresql","configuration",config,"reason","Prueba")));
            assertEquals(201,created.statusCode());UUID s=UUID.fromString((String)data(created).get("id"));
            assertEquals(200,guardar(b,f,s,0,null,env("TIC_SOURCE_FIXTURE_PASSWORD")).statusCode());state(b,f,s,"activations",1,null);
            var result=probar(b,f,s,2);assertEquals(200,result.statusCode());assertEquals("origin_unavailable",data(result).get("code"));
        }
    }
    @Test void timeoutDeConsultaRealSeClasificaSinExponerSql()throws Exception{
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f)){
            UUID s=conectado(b,f);var source=repo.buscarFuente(f.project(),s).orElseThrow();
            var e=assertThrows(ConexionFuenteException.class,()->como(f,()->acceso.ejecutar(source,SecretosApi.Uso.PROBAR_CONEXION,c->{
                try(var st=c.createStatement()){st.setQueryTimeout(1);try(var rs=st.executeQuery("SELECT pg_sleep(3)")){return true;}}
            })));assertEquals(ConexionFuenteException.Codigo.TIMEOUT,e.codigo());assertFalse(e.getMessage().contains("pg_sleep"));
        }
    }
    @Test void escriturasConcurrentesNoCreanReferenciasHuerfanas()throws Exception{
        F f=fixture("GESTOR_CATALOGO");try(var b=sesion(f);var pool=Executors.newFixedThreadPool(2)){
            UUID s=crear(b,f,true);var t=b.csrf();var h=Map.of((String)t.get("header_name"),(String)t.get("token"));var start=new CountDownLatch(1);String value=material(0,null,env("TIC_SOURCE_FIXTURE_PASSWORD"),"Concurrencia");
            var x=pool.submit(()->{start.await();return b.request("PUT",ruta(f)+"/"+s+"/credentials",value,"application/json",h).statusCode();});
            var y=pool.submit(()->{start.await();return b.request("PUT",ruta(f)+"/"+s+"/credentials",value,"application/json",h).statusCode();});start.countDown();
            var codes=new ArrayList<>(List.of(x.get(15,TimeUnit.SECONDS),y.get(15,TimeUnit.SECONDS)));Collections.sort(codes);assertEquals(List.of(200,409),codes);assertEquals(1,count(f,"secretos.referencia"));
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
            if((path.contains("/credentials")||path.contains("/connection-tests"))&&!r.body().isBlank()){
                assertFalse(r.body().contains(env("TIC_SOURCE_FIXTURE_PASSWORD")));assertFalse(r.body().contains(env("TIC_SOURCE_FIXTURE_USER")));
                for(String key:List.of("password","username","ciphertext","nonce","key_id","credential_ref"))assertFalse(r.body().contains("\""+key+"\""));
                String schema=r.statusCode()>=400?"Problem":path.endsWith("/connection-tests")?"ConnectionResponse":"CredentialResponse";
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

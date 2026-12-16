package org.dataanaliticsent.TroncoComun.lecturas;

import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import org.dataanaliticsent.Catalogo.internal.infraestructura.AlmacenCsvLocal;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

@Tag("postgres")
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,properties={"server.servlet.session.cookie.secure=false","tic.auth.login-ip-limit=1000"})
class LecturasHttpPostgresTests {
    static final String PASSWORD="LecturasPrueba!2026";
    static final List<Map<String,Object>> evidence=Collections.synchronizedList(new ArrayList<>());
    @Value("${local.server.port}")int port;
    @Value("${tic.catalogo.csv.directory}")String csvRoot;
    @Autowired JdbcClient jdbc;
    @Autowired PasswordEncoder encoder;
    @Autowired ObjectMapper json;
    @Autowired ProveedorOrigenLectura proveedor;
    @Autowired org.springframework.security.core.userdetails.UserDetailsService usuarios;
    @MockitoSpyBean AlmacenCsvLocal almacen;
    @AfterAll static void evidencia()throws Exception{var p=Path.of("target/contract-evidence/tc12.json");Files.createDirectories(p.getParent());Files.writeString(p,new ObjectMapper().writeValueAsString(evidence),StandardCharsets.UTF_8);}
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


    record Dataset(UUID source,UUID asset,UUID version,List<UUID> fields){}
    @SuppressWarnings("unchecked")private static Map<String,Object> map(Object o){return (Map<String,Object>)o;}
    private F root(){var f=fixture("ADMIN_SISTEMA");jdbc.sql("INSERT INTO autorizacion.asignacion_rol(id,user_id,role_id,scope_type,assigned_by) SELECT :id,:u,id,'PLATFORM',:u FROM autorizacion.rol WHERE code='ADMIN_SISTEMA'").param("id",UUID.randomUUID()).param("u",f.user()).update();return f;}
    private Dataset dataset(Browser b,F f,String csv)throws Exception{
        UUID file=upload(b,f,csv),source=source(b,f,file);enable(b,f,source);var result=discover(b,f,source,1);assertEquals(201,result.statusCode(),result.body());var d=data(result);UUID asset=UUID.fromString((String)d.get("asset_id")),version=UUID.fromString((String)d.get("metadata_version_id"));
        var fields=jdbc.sql("SELECT id FROM catalogo.campo WHERE asset_id=:id ORDER BY position").param("id",asset).query(UUID.class).list();return new Dataset(source,asset,version,fields);
    }
    private Dataset dataset(Browser b,F f)throws Exception{return dataset(b,f,"id,codigo,nota\n1,001,José 😀\n1,,invalid_boolean\n");}
    private String grants(F f){return "/api/v1/organizations/"+f.org()+"/projects/"+f.project()+"/content-grants";}
    private String reads(F f){return "/api/v1/projects/"+f.project()+"/reads";}
    @SuppressWarnings("unchecked") private List<Map<String,Object>> list(HttpResponse<String> r){return (List<Map<String,Object>>)body(r).get("data");}
    private List<Map<String,Object>> grant(Browser admin,F f,Dataset d,String...permissions)throws Exception{
        var r=write(admin,grants(f),json.writeValueAsString(Map.of("assignment_id",f.assignment(),"resource_scope","ASSET","resource_id",d.asset(),"permissions",List.of(permissions),"reason","Concesión explícita de prueba")),"application/json");assertEquals(201,r.statusCode(),r.body());return list(r);
    }
    private String request(Dataset d,int rows,int bytes){return json.writeValueAsString(Map.of("asset_id",d.asset(),"metadata_version_id",d.version(),"field_ids",d.fields(),"mode","live","max_rows",rows,"max_bytes",bytes,"timeout_ms",60000));}
    private HttpResponse<String> read(Browser b,F f,Dataset d)throws Exception{return write(b,reads(f),request(d,10000,1048576),"application/json");}
    private Map<String,Object> receipt(HttpResponse<String> r){return map(data(r).get("read"));}
    @SuppressWarnings("unchecked") private List<Map<String,Object>> records(HttpResponse<String> r){return (List<Map<String,Object>>)data(r).get("records");}
    private void all(Browser root,F f,Dataset d)throws Exception{grant(root,f,d,"tc13.reads.create","tc13.content.read","tc13.reads.receipts.read");}
    @Test void spiRechazaSnapshotDeOtroArchivoAntesDeAbrirContenido()throws Exception{
        var f=fixture("GESTOR_CATALOGO");
        try(var b=sesion(f);var admin=sesion(root())){
            var autorizado=dataset(b,f);var otro=dataset(b,f,"id,codigo,nota\n8,999,OTRO_ARCHIVO\n");
            all(admin,f,autorizado);
            var context=org.springframework.security.core.context.SecurityContextHolder.createEmptyContext();
            context.setAuthentication(org.springframework.security.authentication.UsernamePasswordAuthenticationToken.authenticated(usuarios.loadUserByUsername(f.email()),null,List.of()));
            org.springframework.security.core.context.SecurityContextHolder.setContext(context);
            try{
                var origin=proveedor.resolver(f.project(),autorizado.asset(),autorizado.version(),autorizado.fields());
                UUID otroArchivo=UUID.fromString(jdbc.sql("SELECT connection_configuration->>'file_ref' FROM catalogo.fuente WHERE id=:id").param("id",otro.source()).query(String.class).single());
                var mixed=new ProveedorOrigenLectura.Origen(origin.organizationId(),origin.projectId(),otro.source(),origin.assetId(),origin.metadataVersionId(),origin.sourceRevision(),otroArchivo,origin.sha256(),origin.sizeBytes(),origin.delimiter(),origin.columns());
                clearInvocations(almacen);
                assertEquals(LecturasException.Codigo.SOURCE_CHANGED,assertThrows(LecturasException.class,()->proveedor.conContenido(mixed,Long.MAX_VALUE,r->null)).codigo());
                verify(almacen,never()).conContenido(any(),anyLong(),any());
            }finally{org.springframework.security.core.context.SecurityContextHolder.clearContext();}
        }
    }
    private void revokeGrant(Browser root,F f,Map<String,Object> grant)throws Exception{assertEquals(204,write(root,grants(f)+"/"+grant.get("id")+"/revocations","{\"reason\":\"Retirar concesión\"}","application/json").statusCode());}

    @Test void noHayConcesionesAutomaticasNiAccesoDeAdministrador()throws Exception{
        F f=fixture("GESTOR_CATALOGO"),admin=root();try(var b=sesion(f);var root=sesion(admin)){
            var d=dataset(b,f);assertEquals(403,read(b,f,d).statusCode());assertTrue(Set.of(403,404).contains(read(root,f,d).statusCode()));
            verify(almacen,never()).conContenido(any(),anyLong(),any());assertEquals(0,count(f,"lectura.recibo"));
            assertEquals(0L,jdbc.sql("SELECT count(*) FROM autorizacion.rol_permiso rp JOIN autorizacion.permiso p ON p.id=rp.permission_id WHERE p.code LIKE 'tc13.%'").query(Long.class).single());
        }
    }
    @Test void lecturaRealConservaAnomaliasOrdenUnicodeYReciboNuncaGuardaFilas()throws Exception{
        F f=fixture("GESTOR_CATALOGO"),admin=root();try(var b=sesion(f);var root=sesion(admin)){
            var d=dataset(b,f);all(root,f,d);var r=read(b,f,d);assertEquals(201,r.statusCode(),r.body());assertEquals("COMPLETED",receipt(r).get("execution_state"));assertEquals(2,records(r).size());
            assertTrue(r.body().contains("José 😀"));assertTrue(r.body().contains("invalid_boolean"));assertTrue(r.body().contains("001"));assertTrue(r.body().contains("\"raw_value\":\"\""));
            var q=b.get(reads(f)+"/"+receipt(r).get("read_id"));assertEquals(200,q.statusCode());assertEquals(receipt(r),data(q));
            assertEquals(f.org(),jdbc.sql("SELECT organization_id FROM auditoria.evento WHERE resource_type='lectura.recibo' AND resource_id=:id").param("id",UUID.fromString((String)receipt(r).get("read_id"))).query(UUID.class).single());assertFalse(q.body().contains("records"));assertFalse(q.body().contains("José"));
            String stored=jdbc.sql("SELECT row_to_json(r)::text FROM lectura.recibo r WHERE project_id=:id").param("id",f.project()).query(String.class).single();assertFalse(stored.contains("José"));assertFalse(stored.contains("invalid_boolean"));
            String audit=jdbc.sql("SELECT string_agg(safe_details::text,',') FROM auditoria.evento WHERE project_id=:id").param("id",f.project()).query(String.class).single();assertFalse(audit.contains("invalid_boolean"));assertFalse(audit.contains("José"));
            assertEquals(1,count(f,"lectura.recibo"));assertEquals(3,list(b.get("/api/v1/auth/contexts/"+f.project()+"/permissions")).stream().filter(g->String.valueOf(g.get("permission")).startsWith("tc13.")).count());
        }
    }
    @Test void crearLeerContenidoYConsultarReciboSonPermisosIndependientes()throws Exception{
        F f=fixture("GESTOR_CATALOGO"),admin=root();try(var b=sesion(f);var root=sesion(admin)){
            var d=dataset(b,f);grant(root,f,d,"tc13.reads.create");assertEquals(403,read(b,f,d).statusCode());
            grant(root,f,d,"tc13.content.read");var r=read(b,f,d);assertEquals(201,r.statusCode());assertEquals(403,b.get(reads(f)+"/"+receipt(r).get("read_id")).statusCode());
            var extra=grant(root,f,d,"tc13.reads.receipts.read");assertEquals(200,b.get(reads(f)+"/"+receipt(r).get("read_id")).statusCode());revokeGrant(root,f,extra.getFirst());assertEquals(403,b.get(reads(f)+"/"+receipt(r).get("read_id")).statusCode());
        }
    }
    @Test void limitesFilasBytesYVacioSonEstadosExplicitos()throws Exception{
        F f=fixture("GESTOR_CATALOGO"),admin=root();try(var b=sesion(f);var root=sesion(admin)){
            var d=dataset(b,f);all(root,f,d);var rows=write(b,reads(f),request(d,1,1048576),"application/json");assertEquals(201,rows.statusCode());assertEquals("FAILED",receipt(rows).get("execution_state"));assertEquals("ROW_LIMIT",map(receipt(rows).get("scope")).get("partial_reason"));assertEquals(1,records(rows).size());assertNull(map(receipt(rows).get("counts")).get("expected_rows"));
            var bytes=write(b,reads(f),request(d,10,2),"application/json");assertEquals(201,bytes.statusCode());assertEquals("BYTE_LIMIT",map(receipt(bytes).get("scope")).get("partial_reason"));assertTrue(records(bytes).isEmpty());
            var empty=dataset(b,f,"id,codigo,nota\n");all(root,f,empty);var r=read(b,f,empty);assertEquals(201,r.statusCode());assertEquals("COMPLETED",receipt(r).get("execution_state"));assertTrue(records(r).isEmpty());assertNull(map(receipt(r).get("counts")).get("coverage_ratio"));
        }
    }
    @Test void proyeccionSeValidaContraVersionSinExigirPermisoDeDiccionario()throws Exception{
        F f=fixture("GESTOR_CATALOGO"),admin=root();try(var b=sesion(f);var root=sesion(admin)){
            var d=dataset(b,f);all(root,f,d);
            var reversed=new Dataset(d.source(),d.asset(),d.version(),d.fields().reversed());var r=read(b,f,reversed);assertEquals(201,r.statusCode());assertEquals(d.fields().getLast().toString(),map(((List<?>)records(r).getFirst().get("values")).getFirst()).get("field_id"));
            assertEquals(409,read(b,f,new Dataset(d.source(),d.asset(),UUID.randomUUID(),d.fields())).statusCode());assertEquals(422,read(b,f,new Dataset(d.source(),d.asset(),d.version(),List.of(UUID.randomUUID()))).statusCode());
        }
    }
    @Test void sesionCsrfJsonEstrictoYCapturasAunNoDisponibles()throws Exception{
        F f=fixture("GESTOR_CATALOGO"),admin=root();try(var b=sesion(f);var root=sesion(admin);var anon=new Browser()){
            var d=dataset(b,f);all(root,f,d);assertEquals(401,write(anon,reads(f),request(d,10,10000),"application/json").statusCode());assertEquals(403,b.request("POST",reads(f),request(d,10,10000),"application/json",Map.of()).statusCode());
            for(String value:List.of(request(d,10,10000).replace("\"mode\":\"live\"","\"mode\":\"live\",\"actor\":\"otro\""),request(d,10,10000)+" {}",request(d,10,10000).replace("\"max_rows\":10","\"max_rows\":\"10\"")))assertEquals(422,write(b,reads(f),value,"application/json").statusCode());
            assertEquals(413,write(b,reads(f),"x".repeat(65537),"application/json").statusCode());assertEquals(415,write(b,reads(f),request(d,10,10000),"text/plain").statusCode());
            assertEquals(503,write(b,reads(f),request(d,10,10000).replace("\"live\"","\"capture\""),"application/json").statusCode());assertEquals(0,count(f,"lectura.recibo"));
        }
    }
    @Test void fuenteDeshabilitadaYProyectoArchivadoImpidenNuevasLecturasPeroConservanRecibos()throws Exception{
        F f=fixture("GESTOR_CATALOGO"),admin=root();try(var b=sesion(f);var root=sesion(admin)){
            var d=dataset(b,f);all(root,f,d);var r=read(b,f,d);String location=reads(f)+"/"+receipt(r).get("read_id");
            assertEquals(200,write(b,sources(f)+"/"+d.source()+"/deactivations","{\"expected_revision\":1,\"reason\":\"Pausa\"}","application/json").statusCode());assertEquals(409,read(b,f,d).statusCode());assertEquals(200,b.get(location).statusCode());
            jdbc.sql("UPDATE contexto.proyecto SET status='archived' WHERE id=:p").param("p",f.project()).update();assertEquals(404,read(b,f,d).statusCode());assertEquals(200,b.get(location).statusCode());
        }
    }
    @Test void revocacionDuranteIoDescartaContenidoYNoPublicaRecibo()throws Exception{
        F f=fixture("GESTOR_CATALOGO"),admin=root();try(var b=sesion(f);var root=sesion(admin)){
            var d=dataset(b,f);all(root,f,d);doAnswer(inv->{var v=inv.callRealMethod();revoke(f);return v;}).when(almacen).conContenido(any(),anyLong(),any());
            var r=read(b,f,d);assertEquals(403,r.statusCode());assertFalse(r.body().contains("invalid_boolean"));assertEquals(0,count(f,"lectura.recibo"));
        }
    }
    @Test void cambioDeFuenteDuranteIoDescartaContenido()throws Exception{
        F f=fixture("GESTOR_CATALOGO"),admin=root();try(var b=sesion(f);var root=sesion(admin)){
            var d=dataset(b,f);all(root,f,d);doAnswer(inv->{var v=inv.callRealMethod();jdbc.sql("UPDATE catalogo.fuente SET revision=revision+1 WHERE id=:s").param("s",d.source()).update();return v;}).when(almacen).conContenido(any(),anyLong(),any());
            assertEquals(409,read(b,f,d).statusCode());assertEquals(0,count(f,"lectura.recibo"));
        }
    }
    @Test void auditoriaFallidaRevierteReciboYNoEntregaFilas()throws Exception{
        F f=fixture("GESTOR_CATALOGO"),admin=root();try(var b=sesion(f);var root=sesion(admin)){
            var d=dataset(b,f);all(root,f,d);jdbc.sql("CREATE FUNCTION auditoria.fallo_tc12() RETURNS trigger LANGUAGE plpgsql AS $$ BEGIN IF NEW.action='tc13.read.create' THEN RAISE EXCEPTION 'SINTETICO'; END IF; RETURN NEW; END $$").update();jdbc.sql("CREATE TRIGGER fallo_tc12 BEFORE INSERT ON auditoria.evento FOR EACH ROW EXECUTE FUNCTION auditoria.fallo_tc12()").update();
            try{var r=read(b,f,d);assertEquals(503,r.statusCode());assertFalse(r.body().contains("invalid_boolean"));assertEquals(0,count(f,"lectura.recibo"));}
            finally{jdbc.sql("DROP TRIGGER fallo_tc12 ON auditoria.evento").update();jdbc.sql("DROP FUNCTION auditoria.fallo_tc12()").update();}
        }
    }
    @Test void contenidoCorruptoFallaConReciboSinExponerValores()throws Exception{
        F f=fixture("GESTOR_CATALOGO"),admin=root();try(var b=sesion(f);var root=sesion(admin)){
            var d=dataset(b,f);all(root,f,d);String ref=jdbc.sql("SELECT connection_configuration->>'file_ref' FROM catalogo.fuente WHERE id=:id").param("id",d.source()).query(String.class).single();Files.writeString(Path.of(csvRoot).resolve(ref+".csv"),"CONTENIDO_ALTERADO");
            var r=read(b,f,d);assertEquals(201,r.statusCode());assertEquals("FAILED",receipt(r).get("execution_state"));assertTrue(records(r).isEmpty());assertFalse(r.body().contains("CONTENIDO_ALTERADO"));
        }
    }
    @Test void ioNoMantieneTransaccionYTimeoutEntregaEstadoFallido()throws Exception{
        F f=fixture("GESTOR_CATALOGO"),admin=root();try(var b=sesion(f);var root=sesion(admin)){
            var d=dataset(b,f);all(root,f,d);doAnswer(inv->{assertFalse(TransactionSynchronizationManager.isActualTransactionActive());Thread.sleep(10);return inv.callRealMethod();}).when(almacen).conContenido(any(),anyLong(),any());
            var r=write(b,reads(f),request(d,10,10000).replace("60000","1"),"application/json");assertEquals(201,r.statusCode());assertEquals("TIMEOUT",map(receipt(r).get("scope")).get("partial_reason"));assertTrue(records(r).isEmpty());
        }
    }
    @Test void concederNoAmpliaAlcanceFuncionalNiSeReasignaSoloTrasCambioDeRol()throws Exception{
        F f=fixture("GESTOR_CATALOGO"),admin=root();try(var b=sesion(f);var root=sesion(admin)){
            var d=dataset(b,f);all(root,f,d);revoke(f);UUID replacement=UUID.randomUUID();
            jdbc.sql("INSERT INTO autorizacion.asignacion_rol(id,user_id,role_id,scope_type,project_membership_id,project_id,assigned_by) SELECT :id,user_id,role_id,scope_type,project_membership_id,project_id,assigned_by FROM autorizacion.asignacion_rol WHERE id=:old").param("id",replacement).param("old",f.assignment()).update();
            jdbc.sql("INSERT INTO autorizacion.alcance_asignacion(id,role_assignment_id,project_id,resource_scope) VALUES(:id,:a,:p,'PROJECT')").param("id",UUID.randomUUID()).param("a",replacement).param("p",f.project()).update();
            assertEquals(403,read(b,f,d).statusCode());assertEquals(3L,jdbc.sql("SELECT count(*) FROM autorizacion.concesion_contenido WHERE role_assignment_id=:a AND status='active'").param("a",f.assignment()).query(Long.class).single());
        }
    }
    @Test void grantNoPuedeSubirDeActivoAFuenteNiCruzarEmpresa()throws Exception{
        F f=fixture("GESTOR_CATALOGO"),admin=root();try(var b=sesion(f);var root=sesion(admin)){
            var d=dataset(b,f);jdbc.sql("DELETE FROM autorizacion.alcance_asignacion WHERE role_assignment_id=:a").param("a",f.assignment()).update();
            jdbc.sql("INSERT INTO autorizacion.alcance_asignacion(id,role_assignment_id,project_id,resource_scope,asset_id) VALUES(:id,:a,:p,'ASSET',:asset)").param("id",UUID.randomUUID()).param("a",f.assignment()).param("p",f.project()).param("asset",d.asset()).update();
            var body=Map.of("assignment_id",f.assignment(),"resource_scope","SOURCE","resource_id",d.source(),"permissions",List.of("tc13.reads.create"),"reason","No ampliar");assertEquals(409,write(root,grants(f),json.writeValueAsString(body),"application/json").statusCode());
            all(root,f,d);assertEquals(201,read(b,f,d).statusCode());
            assertEquals(404,write(root,grants(admin),json.writeValueAsString(body),"application/json").statusCode());
        }
    }
    @Test void concesionesDuplicadasNoDejanOtorgamientoParcialYRecibosSonInmutables()throws Exception{
        F f=fixture("GESTOR_CATALOGO"),admin=root();try(var b=sesion(f);var root=sesion(admin)){
            var d=dataset(b,f);grant(root,f,d,"tc13.content.read");
            var body=Map.of("assignment_id",f.assignment(),"resource_scope","ASSET","resource_id",d.asset(),"permissions",List.of("tc13.reads.create","tc13.content.read"),"reason","Duplicado");assertEquals(409,write(root,grants(f),json.writeValueAsString(body),"application/json").statusCode());
            assertEquals(1,count(f,"autorizacion.concesion_contenido"));grant(root,f,d,"tc13.reads.create","tc13.reads.receipts.read");assertEquals(201,read(b,f,d).statusCode());
            assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.sql("UPDATE lectura.recibo SET returned_rows=0 WHERE project_id=:p").param("p",f.project()).update());
        }
    }
    @Test void dosLecturasConcurrentesConservanIdsDistintosSinCompartirContenido()throws Exception{
        F f=fixture("GESTOR_CATALOGO"),admin=root();try(var b=sesion(f);var root=sesion(admin);var pool=Executors.newFixedThreadPool(2)){
            var d=dataset(b,f);all(root,f,d);var t=b.csrf();var h=Map.of((String)t.get("header_name"),(String)t.get("token"));Callable<HttpResponse<String>> run=()->b.request("POST",reads(f),request(d,10,10000),"application/json",h);var a=pool.submit(run);var c=pool.submit(run);var one=a.get(15,TimeUnit.SECONDS);var two=c.get(15,TimeUnit.SECONDS);assertEquals(201,one.statusCode());assertEquals(201,two.statusCode());assertNotEquals(receipt(one).get("read_id"),receipt(two).get("read_id"));assertEquals(2,count(f,"lectura.recibo"));
        }
    }
    @Test void terceraLecturaNoEncolaMientrasDosEstanEnIo()throws Exception{
        F f=fixture("GESTOR_CATALOGO"),admin=root();try(var b=sesion(f);var root=sesion(admin);var pool=Executors.newFixedThreadPool(2)){
            var d=dataset(b,f);all(root,f,d);var started=new CountDownLatch(2);var finish=new CountDownLatch(1);
            doAnswer(inv->{started.countDown();assertTrue(finish.await(10,TimeUnit.SECONDS));return inv.callRealMethod();}).when(almacen).conContenido(any(),anyLong(),any());
            var t=b.csrf();var h=Map.of((String)t.get("header_name"),(String)t.get("token"));Callable<HttpResponse<String>> run=()->b.request("POST",reads(f),request(d,10,10000),"application/json",h);
            var first=pool.submit(run);var second=pool.submit(run);try{assertTrue(started.await(5,TimeUnit.SECONDS));assertEquals(503,read(b,f,d).statusCode());}finally{finish.countDown();}
            assertEquals(201,first.get(15,TimeUnit.SECONDS).statusCode());assertEquals(201,second.get(15,TimeUnit.SECONDS).statusCode());
        }
    }
    @Test void permisoDeContenidoNoDependeDeLeerElDiccionario()throws Exception{
        F f=fixture("GESTOR_CATALOGO"),admin=root();try(var b=sesion(f);var root=sesion(admin)){
            var d=dataset(b,f);all(root,f,d);
            jdbc.sql("UPDATE autorizacion.permiso SET available=false WHERE code IN ('m1.dictionary.read','m1.assets.read')").update();
            try{assertEquals(201,read(b,f,d).statusCode());assertEquals(403,b.get("/api/v1/projects/"+f.project()+"/assets/"+d.asset()).statusCode());}
            finally{jdbc.sql("UPDATE autorizacion.permiso SET available=true WHERE code IN ('m1.dictionary.read','m1.assets.read')").update();}
        }
    }
    @Test void matrizDePermisosTc13PorConcesion()throws Exception{
        F f=fixture("GESTOR_CATALOGO"),admin=root();try(var b=sesion(f);var root=sesion(admin)){
            var d=dataset(b,f);
            grant(root,f,d,"tc13.content.read");assertEquals(403,read(b,f,d).statusCode());
            var porActivo=grant(root,f,d,"tc13.reads.create");assertEquals(201,read(b,f,d).statusCode());
            revokeGrant(root,f,porActivo.getFirst());assertEquals(403,read(b,f,d).statusCode());
            var r=write(root,grants(f),json.writeValueAsString(Map.of("assignment_id",f.assignment(),"resource_scope","SOURCE","resource_id",d.source(),"permissions",List.of("tc13.reads.create"),"reason","Concesión por fuente")),"application/json");
            assertEquals(201,r.statusCode(),r.body());assertEquals(201,read(b,f,d).statusCode());
            revokeGrant(root,f,list(r).getFirst());assertEquals(403,read(b,f,d).statusCode());
            assertEquals(2,count(f,"lectura.recibo"));
        }
    }
    @Test void recibosYFichasDeCapturaSonInmutablesYSoloElContenidoSeBorra()throws Exception{
        F f=fixture("GESTOR_CATALOGO"),admin=root();try(var b=sesion(f);var root=sesion(admin)){
            var d=dataset(b,f);all(root,f,d);UUID read=UUID.fromString((String)receipt(read(b,f,d)).get("read_id"));
            UUID captureRead=UUID.randomUUID(),capture=UUID.randomUUID();
            jdbc.sql("""
                INSERT INTO lectura.recibo(id,execution_id,origin_request_id,organization_id,project_id,source_id,asset_id,metadata_version_id,field_ids,requested_by,
                    observed_at,mode,execution_state,scope_complete,partial_reason,returned_rows,expected_rows,serialized_bytes,coverage_ratio,representation)
                SELECT :id,gen_random_uuid(),origin_request_id,organization_id,project_id,source_id,asset_id,metadata_version_id,field_ids,requested_by,
                    observed_at,'capture',execution_state,scope_complete,partial_reason,returned_rows,expected_rows,serialized_bytes,coverage_ratio,representation
                FROM lectura.recibo WHERE id=:read""").param("id",captureRead).param("read",read).update();
            jdbc.sql("INSERT INTO lectura.captura(id,read_id,project_id,expires_at,content_hash,row_count) VALUES(:id,:read,:p,now()+interval '7 days',repeat('a',64),1)")
                .param("id",capture).param("read",captureRead).param("p",f.project()).update();
            jdbc.sql("INSERT INTO lectura.captura_bloque(capture_id,project_id,chunk_index,row_count,records) VALUES(:id,:p,0,1,'[[]]'::jsonb)").param("id",capture).param("p",f.project()).update();
            for(String sql:List.of("UPDATE lectura.recibo SET returned_rows=0 WHERE id=:id","DELETE FROM lectura.recibo WHERE id=:id"))
                assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.sql(sql).param("id",read).update(),sql);
            for(String sql:List.of("UPDATE lectura.captura SET row_count=0 WHERE id=:id","DELETE FROM lectura.captura WHERE id=:id"))
                assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.sql(sql).param("id",capture).update(),sql);
            assertThrows(org.springframework.dao.DataAccessException.class,()->jdbc.sql("UPDATE lectura.captura_bloque SET row_count=1 WHERE capture_id=:id").param("id",capture).update());
            assertEquals(1,jdbc.sql("DELETE FROM lectura.captura_bloque WHERE capture_id=:id").param("id",capture).update());
            assertEquals(1L,jdbc.sql("SELECT count(*) FROM lectura.captura WHERE id=:id").param("id",capture).query(Long.class).single());
            assertEquals(2,count(f,"lectura.recibo"));
        }
    }
    @Test void topeDeRecibosCuentaSoloLasUltimas24Horas()throws Exception{
        F f=fixture("GESTOR_CATALOGO"),admin=root();try(var b=sesion(f);var root=sesion(admin)){
            var d=dataset(b,f);all(root,f,d);UUID read=UUID.fromString((String)receipt(read(b,f,d)).get("read_id"));
            String copias="""
                INSERT INTO lectura.recibo(id,execution_id,origin_request_id,organization_id,project_id,source_id,asset_id,metadata_version_id,field_ids,requested_by,
                    observed_at,mode,execution_state,scope_complete,partial_reason,returned_rows,expected_rows,serialized_bytes,coverage_ratio,representation)
                SELECT gen_random_uuid(),gen_random_uuid(),origin_request_id,organization_id,project_id,source_id,asset_id,metadata_version_id,field_ids,requested_by,
                    now()-CAST(:edad AS interval),mode,execution_state,scope_complete,partial_reason,returned_rows,expected_rows,serialized_bytes,coverage_ratio,representation
                FROM lectura.recibo, generate_series(1,:n) WHERE id=:read""";
            jdbc.sql(copias).param("edad","25 hours").param("n",1500).param("read",read).update();
            assertEquals(201,read(b,f,d).statusCode());
            jdbc.sql(copias).param("edad","1 hour").param("n",998).param("read",read).update();
            var r=read(b,f,d);assertEquals(409,r.statusCode(),r.body());
            assertEquals(1500+998+2,count(f,"lectura.recibo"));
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
            if((path.contains("/reads")||path.contains("/content-grants"))&&!r.body().isBlank()){
                String schema=r.statusCode()>=400?"Problem":path.contains("/content-grants")?(method.equals("GET")?"GrantList":"GrantResponse"):method.equals("GET")?"ReceiptResponse":"ReadResponse";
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

package org.dataanaliticsent.Catalogo.internal.infraestructura;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.util.*;
import java.util.concurrent.Semaphore;
import org.dataanaliticsent.Catalogo.*;
import org.dataanaliticsent.Catalogo.internal.aplicacion.LimitesDescubrimiento;
import org.dataanaliticsent.Catalogo.internal.dominio.*;
import org.dataanaliticsent.TroncoComun.secretos.*;
import org.dataanaliticsent.TroncoComun.secretos.SecretosApi.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.*;
@Component
public class AccesoFuentesProtegido implements PruebaConexionFuente {
    @FunctionalInterface public interface Operacion<T>{T ejecutar(Connection connection)throws SQLException;}
    private record Resultado<T>(T value,ConexionFuenteException.Codigo error,DescubrimientoFallidoException.Codigo discovery){}
    private final SecretosApi secretos;private final RepositorioCatalogo repo;private final PoliticaConexionFuentes politica;
    private final LimitesDescubrimiento limites;private final Semaphore cupos;private final String sslRootCert;
    public AccesoFuentesProtegido(SecretosApi secretos,RepositorioCatalogo repo,PoliticaConexionFuentes politica,LimitesDescubrimiento limites,
        @Value("${tic.catalogo.postgres.max-connections:4}") int max,@Value("${tic.catalogo.postgres.ssl-root-cert:}") String sslRootCert){
        if(max<1||max>16)throw new IllegalArgumentException("Límite de conexiones inválido");
        this.secretos=secretos;this.repo=repo;this.politica=politica;this.limites=limites;cupos=new Semaphore(max);this.sslRootCert=sslRootCert;
    }
    public static String url(DestinoConexion d){
        try{return "jdbc:"+new URI("postgresql",null,d.host(),d.port(),null,null,null).toASCIIString()+"/"+URLEncoder.encode(d.database(),StandardCharsets.UTF_8).replace("+","%20");}
        catch(URISyntaxException e){throw new ConexionFuenteException(ConexionFuenteException.Codigo.INVALID);}
    }
    public static String urlMysql(DestinoConexion d){
        try{return "jdbc:"+new URI("mysql",null,d.host(),d.port(),null,null,null).toASCIIString()+"/"+URLEncoder.encode(d.database(),StandardCharsets.UTF_8).replace("+","%20");}
        catch(URISyntaxException e){throw new ConexionFuenteException(ConexionFuenteException.Codigo.INVALID);}
    }
    @Transactional(propagation=Propagation.NOT_SUPPORTED)
    public <T>T ejecutar(FuenteDatos fuente,Uso uso,Operacion<T> tarea){
        if(fuente.status()!=FuenteDatos.Estado.ENABLED)throw new ConexionFuenteException(ConexionFuenteException.Codigo.SOURCE_DISABLED);
        var target=DestinoFuenteConexion.destino(fuente);politica.exigir(fuente.type(),target);boolean mysql=fuente.type()==FuenteDatos.Tipo.MYSQL;UUID reference=DestinoFuenteConexion.referencia(fuente);
        if(!cupos.tryAcquire())throw new ConexionFuenteException(ConexionFuenteException.Codigo.BUSY);
        try{
            Resultado<T> result=secretos.usarConexion(fuente.projectId(),fuente.id(),reference,target,uso,material->{
                char[] u=material.usuario(),p=material.clave();var props=new Properties();
                try{
                    props.setProperty("user",new String(u));props.setProperty("password",new String(p));
                    if(mysql)propiedadesMysql(props,target);else propiedadesPostgres(props,target);
                    try(Connection conn=DriverManager.getConnection(mysql?urlMysql(target):url(target),props)){
                        conn.setReadOnly(true);conn.setAutoCommit(false);return new Resultado<T>(tarea.ejecutar(conn),null,null);
                    }catch(SQLException e){return new Resultado<T>(null,codigo(e),null);}
                    catch(DescubrimientoFallidoException e){return new Resultado<T>(null,null,e.codigo());}
                }finally{Arrays.fill(u,'\0');Arrays.fill(p,'\0');props.clear();}
            });
            if(!repo.buscarFuente(fuente.projectId(),fuente.id()).filter(fuente::equals).isPresent())throw new ConexionFuenteException(ConexionFuenteException.Codigo.CONFLICT);
            if(result.discovery()!=null)throw new DescubrimientoFallidoException(result.discovery());
            if(result.error()!=null)throw new ConexionFuenteException(result.error());return result.value();
        }finally{cupos.release();}
    }
    private void propiedadesPostgres(Properties props,DestinoConexion target){
        props.setProperty("sslmode",target.sslmode());
        props.setProperty("connectTimeout",Integer.toString(limites.getConnectTimeoutSeconds()));
        props.setProperty("loginTimeout",Integer.toString(limites.getConnectTimeoutSeconds()));
        props.setProperty("sslResponseTimeout",Integer.toString(Math.min(5000,limites.getConnectTimeoutSeconds()*1000)));
        props.setProperty("socketTimeout",Integer.toString(limites.getSocketTimeoutSeconds()));props.setProperty("cancelSignalTimeout","3");
        if(!sslRootCert.isBlank())props.setProperty("sslrootcert",sslRootCert);
        props.setProperty("gssencmode","disable");props.setProperty("ApplicationName","TIC-M1-metadata");
    }
    /** verify-full exige TLS con verificación de nombre; disable solo llega aquí en loopback con modo local. */
    private void propiedadesMysql(Properties props,DestinoConexion target){
        boolean plain=target.sslmode().equals("disable");
        props.setProperty("sslMode",plain?"DISABLED":"VERIFY_IDENTITY");
        props.setProperty("allowPublicKeyRetrieval",Boolean.toString(plain));
        props.setProperty("connectTimeout",Integer.toString(limites.getConnectTimeoutSeconds()*1000));
        props.setProperty("socketTimeout",Integer.toString(limites.getSocketTimeoutSeconds()*1000));
        props.setProperty("allowLoadLocalInfile","false");props.setProperty("allowUrlInLocalInfile","false");
        props.setProperty("allowMultiQueries","false");props.setProperty("autoDeserialize","false");
        props.setProperty("connectionAttributes","program_name:TIC-M1-metadata");
    }
    @Override @Transactional(propagation=Propagation.NOT_SUPPORTED) public void probar(FuenteDatos f){
        ejecutar(f,Uso.PROBAR_CONEXION,c->{try(var st=c.createStatement()){
            st.setQueryTimeout(Math.min(5,limites.getQueryTimeoutSeconds()));st.setMaxRows(1);
            try(var rs=st.executeQuery("SELECT 1")){if(!rs.next()||rs.getInt(1)!=1)throw new SQLException();}return true;
        }});
    }
    private static ConexionFuenteException.Codigo codigo(SQLException e){
        String state=e.getSQLState();
        if(state!=null&&state.startsWith("28")||e.getErrorCode()==1045)return ConexionFuenteException.Codigo.AUTHENTICATION_FAILED;
        if(e instanceof SQLTimeoutException||"57014".equals(state))return ConexionFuenteException.Codigo.TIMEOUT;
        return ConexionFuenteException.Codigo.ORIGIN_UNAVAILABLE;
    }
}

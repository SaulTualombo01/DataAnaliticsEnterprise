package org.dataanaliticsent.Catalogo.internal.dominio;
import java.util.UUID;
import org.dataanaliticsent.Catalogo.ConexionFuenteException;
import org.dataanaliticsent.TroncoComun.secretos.SecretosApi.DestinoConexion;
/** Destino de red de una fuente PostgreSQL o MySQL; TC-11 lo vincula a la credencial. */
public final class DestinoFuenteConexion {
    private DestinoFuenteConexion(){}
    public static DestinoConexion destino(FuenteDatos f){
        try{
            if(f.type()!=FuenteDatos.Tipo.POSTGRESQL&&f.type()!=FuenteDatos.Tipo.MYSQL)throw new IllegalArgumentException();
            return new DestinoConexion(f.configuration().get("host"),Integer.parseInt(f.configuration().get("port")),
                f.configuration().get("database"),f.configuration().getOrDefault("sslmode","verify-full"));
        }catch(RuntimeException e){throw new ConexionFuenteException(ConexionFuenteException.Codigo.INVALID);}
    }
    public static UUID referencia(FuenteDatos f){
        try{String value=f.credentialRef();UUID ref=UUID.fromString(value);if(!ref.toString().equals(value))throw new IllegalArgumentException();return ref;}
        catch(RuntimeException e){throw new ConexionFuenteException(ConexionFuenteException.Codigo.CREDENTIALS_NOT_CONFIGURED);}
    }
}

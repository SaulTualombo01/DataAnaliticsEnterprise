package org.dataanaliticsent.Catalogo.internal.infraestructura;
import java.util.*;
import org.dataanaliticsent.Catalogo.ConexionFuenteException;
import org.dataanaliticsent.TroncoComun.secretos.SecretosApi.DestinoConexion;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
/** Lista exacta del operador para MySQL, separada de la de PostgreSQL; vacía deniega. */
@Component
public class PoliticaDestinosMysql {
    private final Set<DestinoConexion> allowed;
    private final boolean local;
    public PoliticaDestinosMysql(ObjectMapper json,@Value("${tic.catalogo.mysql.allowed-targets:[]}") String targets,
        @Value("${tic.secrets.allow-local-insecure:false}") boolean local){
        this.local=local;
        try{
            if(targets.length()>32768)throw new IllegalArgumentException();
            var list=json.readValue(targets,DestinoConexion[].class);
            if(list==null||list.length>50)throw new IllegalArgumentException();
            allowed=Set.copyOf(Arrays.asList(list));if(allowed.size()!=list.length)throw new IllegalArgumentException();
        }catch(Exception e){throw new IllegalStateException("Configuración de destinos MySQL inválida");}
    }
    public void exigir(DestinoConexion d){
        if(!allowed.contains(d)||(!d.sslmode().equals("verify-full")&&!(local&&d.sslmode().equals("disable")&&Set.of("127.0.0.1","localhost").contains(d.host()))))
            throw new ConexionFuenteException(ConexionFuenteException.Codigo.TARGET_NOT_ALLOWED);
    }
}

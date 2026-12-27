package org.dataanaliticsent.Catalogo.internal.infraestructura;
import java.net.URI;
import java.util.*;
import org.dataanaliticsent.Catalogo.ConexionFuenteException;
import org.dataanaliticsent.Catalogo.internal.dominio.PoliticaConexionPostgres;
import org.dataanaliticsent.TroncoComun.secretos.SecretosApi.DestinoPostgres;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
@Component
public class PoliticaDestinosPostgres implements PoliticaConexionPostgres {
    private final Set<DestinoPostgres> allowed;
    private final boolean local;
    private final URI plataforma;
    public PoliticaDestinosPostgres(ObjectMapper json,@Value("${tic.catalogo.postgres.allowed-targets:[]}") String targets,
        @Value("${tic.secrets.allow-local-insecure:false}") boolean local,@Value("${spring.datasource.url}") String url){
        this.local=local;
        try{
            if(targets.length()>32768)throw new IllegalArgumentException();
            var list=json.readValue(targets,DestinoPostgres[].class);
            if(list==null||list.length>50)throw new IllegalArgumentException();
            allowed=Set.copyOf(Arrays.asList(list));if(allowed.size()!=list.length)throw new IllegalArgumentException();
            plataforma=URI.create(url.substring(5));
        }catch(Exception e){throw new IllegalStateException("Configuración de destinos PostgreSQL inválida");}
    }
    public void exigir(DestinoPostgres d){
        boolean own=d.host().equalsIgnoreCase(plataforma.getHost())&&d.port()==(plataforma.getPort()<0?5432:plataforma.getPort())
            &&("/"+d.database()).equals(plataforma.getPath());
        if(own||!allowed.contains(d)||(!d.sslmode().equals("verify-full")&&!(local&&d.sslmode().equals("disable")&&Set.of("127.0.0.1","localhost").contains(d.host()))))
            throw new ConexionFuenteException(ConexionFuenteException.Codigo.TARGET_NOT_ALLOWED);
    }
}

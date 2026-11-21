package org.ticfixtures;
import java.util.*;
import org.dataanaliticsent.TroncoComun.secretos.*;
import org.springframework.jdbc.core.simple.JdbcClient;
public final class CredencialesOrigen {
    private CredencialesOrigen(){}
    public static void preparar(JdbcClient jdbc,SecretosApi secretos,UUID project,UUID source,String alias){
        if(!Set.of("fixture","fixture_bad").contains(alias))return;
        jdbc.sql("UPDATE catalogo.fuente SET connection_configuration=connection_configuration||'{\"sslmode\":\"disable\"}'::jsonb WHERE id=:id").param("id",source).update();
        String prefix=alias.equals("fixture")?"TIC_SOURCE_FIXTURE_":"TIC_SOURCE_FIXTURE_BAD_";
        var destino=new SecretosApi.DestinoPostgres(System.getenv(prefix+"HOST"),Integer.parseInt(System.getenv(prefix+"PORT")),System.getenv(prefix+"DATABASE"),"disable");
        char[] user=System.getenv(prefix+"USER").toCharArray(),password=System.getenv(prefix+"PASSWORD").toCharArray();
        try(var material=new CredencialPostgres(user,password)){
            var ref=secretos.registrar(project,source,destino,material,"Origen sintético de prueba");
            jdbc.sql("UPDATE catalogo.fuente SET credential_ref=:ref WHERE id=:id").param("ref",ref.id().toString()).param("id",source).update();
        }finally{Arrays.fill(user,'\0');Arrays.fill(password,'\0');}
    }
}

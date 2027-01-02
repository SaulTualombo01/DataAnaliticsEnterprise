package org.dataanaliticsent.Catalogo.internal.infraestructura;
import org.dataanaliticsent.Catalogo.ConexionFuenteException;
import org.dataanaliticsent.Catalogo.internal.dominio.*;
import org.dataanaliticsent.TroncoComun.secretos.SecretosApi.DestinoConexion;
import org.springframework.stereotype.Component;
@Component
public class PoliticaDestinosFuentes implements PoliticaConexionFuentes {
    private final PoliticaDestinosPostgres postgres;private final PoliticaDestinosMysql mysql;
    public PoliticaDestinosFuentes(PoliticaDestinosPostgres postgres,PoliticaDestinosMysql mysql){this.postgres=postgres;this.mysql=mysql;}
    @Override public void exigir(FuenteDatos.Tipo motor,DestinoConexion destino){
        switch(motor){
            case POSTGRESQL->postgres.exigir(destino);
            case MYSQL->mysql.exigir(destino);
            default->throw new ConexionFuenteException(ConexionFuenteException.Codigo.INVALID);
        }
    }
}

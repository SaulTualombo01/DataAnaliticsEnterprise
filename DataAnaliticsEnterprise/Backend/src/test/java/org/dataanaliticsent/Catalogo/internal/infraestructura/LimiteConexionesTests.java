package org.dataanaliticsent.Catalogo.internal.infraestructura;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import org.dataanaliticsent.Catalogo.*;
import org.dataanaliticsent.Catalogo.internal.aplicacion.LimitesDescubrimiento;
import org.dataanaliticsent.Catalogo.internal.dominio.*;
import org.dataanaliticsent.TroncoComun.secretos.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class LimiteConexionesTests {
    @Test void saturacionSeRechazaSinColaNiSegundoAccesoAlVault()throws Exception{
        var secretos=mock(SecretosApi.class);var repo=mock(RepositorioCatalogo.class);
        var politica=new PoliticaDestinosPostgres(new ObjectMapper(),"[{\"host\":\"db.example.test\",\"port\":5432,\"database\":\"origen\",\"sslmode\":\"verify-full\"}]",false,"jdbc:postgresql://localhost:5432/platform");
        var conector=new AccesoFuentesProtegido(secretos,repo,new PoliticaDestinosFuentes(politica,new PoliticaDestinosMysql(new ObjectMapper(),"[]",false)),new LimitesDescubrimiento(),1,"");
        var id=UUID.randomUUID();var f=new FuenteDatos(id,id,"Saturación",FuenteDatos.Tipo.POSTGRESQL,FuenteDatos.Estado.ENABLED,Map.of("host","db.example.test","port","5432","database","origen"),UUID.randomUUID().toString(),id,Instant.EPOCH,Instant.EPOCH,0);
        var entered=new CountDownLatch(1);var release=new CountDownLatch(1);
        doAnswer(i->{entered.countDown();if(!release.await(5,TimeUnit.SECONDS))throw new AssertionError("No se liberó el cupo de prueba");throw new SecretosException(SecretosException.Codigo.NO_DISPONIBLE);})
            .when(secretos).usarConexion(any(),any(),any(),any(),any(),any());
        try(var pool=Executors.newSingleThreadExecutor()){
            var first=pool.submit(()->assertThrows(SecretosException.class,()->conector.ejecutar(f,SecretosApi.Uso.PROBAR_CONEXION,c->true)));
            assertTrue(entered.await(5,TimeUnit.SECONDS));
            try{var e=assertThrows(ConexionFuenteException.class,()->conector.ejecutar(f,SecretosApi.Uso.PROBAR_CONEXION,c->true));assertEquals(ConexionFuenteException.Codigo.BUSY,e.codigo());}
            finally{release.countDown();}first.get(5,TimeUnit.SECONDS);
        }
        verify(secretos,times(1)).usarConexion(any(),any(),any(),any(),any(),any());
    }
}

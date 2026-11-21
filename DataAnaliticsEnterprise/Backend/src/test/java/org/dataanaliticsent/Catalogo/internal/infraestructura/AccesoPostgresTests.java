package org.dataanaliticsent.Catalogo.internal.infraestructura;
import java.time.Instant;
import java.util.*;
import org.dataanaliticsent.Catalogo.ConexionFuenteException;
import org.dataanaliticsent.Catalogo.internal.dominio.*;
import org.dataanaliticsent.TroncoComun.secretos.SecretosApi.DestinoPostgres;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
/** Sustituye las pruebas del adaptador provisional de entorno retirado. */
class AccesoPostgresTests {
    @Test void urlCodificaBaseYNoAceptaParametrosLibres(){
        String url=AccesoPostgresProtegido.url(new DestinoPostgres("db.example.test",5432,"origen/a?b","verify-full"));
        assertEquals("jdbc:postgresql://db.example.test:5432/origen%2Fa%3Fb",url);assertFalse(url.contains("password"));
    }
    @Test void listaVaciaDeniegaYDestinoDebeCoincidirCompleto(){
        var d=new DestinoPostgres("db.example.test",5432,"origen","verify-full");
        var empty=new PoliticaDestinosPostgres(new ObjectMapper(),"[]",false,"jdbc:postgresql://localhost:5432/platform");
        assertThrows(ConexionFuenteException.class,()->empty.exigir(d));
        String targets="[{\"host\":\"db.example.test\",\"port\":5432,\"database\":\"origen\",\"sslmode\":\"verify-full\"}]";
        var p=new PoliticaDestinosPostgres(new ObjectMapper(),targets,false,"jdbc:postgresql://localhost:5432/platform");
        assertDoesNotThrow(()->p.exigir(d));assertThrows(ConexionFuenteException.class,()->p.exigir(new DestinoPostgres(d.host(),5433,d.database(),d.sslmode())));
        assertThrows(ConexionFuenteException.class,()->p.exigir(new DestinoPostgres(d.host(),d.port(),"otra",d.sslmode())));
    }
    @Test void noHayFallbackAReferenciasDeEntorno(){
        UUID id=UUID.randomUUID();var f=new FuenteDatos(id,id,"Legacy",FuenteDatos.Tipo.POSTGRESQL,FuenteDatos.Estado.ENABLED,Map.of("host","localhost","port","5432","database","db"),"fixture",id,Instant.EPOCH,Instant.EPOCH,0);
        assertThrows(ConexionFuenteException.class,()->DestinoFuentePostgres.referencia(f));
    }
    @Test void transporteInseguroYBasePlataformaSeRechazan(){
        String t="[{\"host\":\"127.0.0.1\",\"port\":5432,\"database\":\"platform\",\"sslmode\":\"verify-full\"},{\"host\":\"localhost\",\"port\":5432,\"database\":\"origen\",\"sslmode\":\"disable\"}]";
        var p=new PoliticaDestinosPostgres(new ObjectMapper(),t,false,"jdbc:postgresql://127.0.0.1:5432/platform");
        assertThrows(ConexionFuenteException.class,()->p.exigir(new DestinoPostgres("127.0.0.1",5432,"platform","verify-full")));
        assertThrows(ConexionFuenteException.class,()->p.exigir(new DestinoPostgres("localhost",5432,"origen","disable")));
    }
    @Test void tipoNativoDesconocidoNoSeInventaALeerDatos() {
        assertEquals(CampoDatos.TipoLogico.UNKNOWN,ExtractorMetadatosPostgres.tipo("jsonb","U"));
        assertEquals(CampoDatos.TipoLogico.UNKNOWN,ExtractorMetadatosPostgres.tipo("bytea","U"));
        assertEquals(CampoDatos.TipoLogico.ARRAY,ExtractorMetadatosPostgres.tipo("_int4","A"));
        assertEquals(CampoDatos.TipoLogico.DATETIME,ExtractorMetadatosPostgres.tipo("timestamptz","D"));
    }
}

package org.dataanaliticsent.Catalogo.internal.infraestructura;
import java.time.Instant;
import java.util.*;
import org.dataanaliticsent.Catalogo.ConexionFuenteException;
import org.dataanaliticsent.Catalogo.internal.dominio.*;
import org.dataanaliticsent.TroncoComun.secretos.SecretosApi.DestinoConexion;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
/** Sustituye las pruebas del adaptador provisional de entorno retirado. */
class AccesoFuentesTests {
    @Test void urlCodificaBaseYNoAceptaParametrosLibres(){
        String url=AccesoFuentesProtegido.url(new DestinoConexion("db.example.test",5432,"origen/a?b","verify-full"));
        assertEquals("jdbc:postgresql://db.example.test:5432/origen%2Fa%3Fb",url);assertFalse(url.contains("password"));
    }
    @Test void listaVaciaDeniegaYDestinoDebeCoincidirCompleto(){
        var d=new DestinoConexion("db.example.test",5432,"origen","verify-full");
        var empty=new PoliticaDestinosPostgres(new ObjectMapper(),"[]",false,"jdbc:postgresql://localhost:5432/platform");
        assertThrows(ConexionFuenteException.class,()->empty.exigir(d));
        String targets="[{\"host\":\"db.example.test\",\"port\":5432,\"database\":\"origen\",\"sslmode\":\"verify-full\"}]";
        var p=new PoliticaDestinosPostgres(new ObjectMapper(),targets,false,"jdbc:postgresql://localhost:5432/platform");
        assertDoesNotThrow(()->p.exigir(d));assertThrows(ConexionFuenteException.class,()->p.exigir(new DestinoConexion(d.host(),5433,d.database(),d.sslmode())));
        assertThrows(ConexionFuenteException.class,()->p.exigir(new DestinoConexion(d.host(),d.port(),"otra",d.sslmode())));
    }
    @Test void noHayFallbackAReferenciasDeEntorno(){
        UUID id=UUID.randomUUID();var f=new FuenteDatos(id,id,"Legacy",FuenteDatos.Tipo.POSTGRESQL,FuenteDatos.Estado.ENABLED,Map.of("host","localhost","port","5432","database","db"),"fixture",id,Instant.EPOCH,Instant.EPOCH,0);
        assertThrows(ConexionFuenteException.class,()->DestinoFuenteConexion.referencia(f));
    }
    @Test void transporteInseguroYBasePlataformaSeRechazan(){
        String t="[{\"host\":\"127.0.0.1\",\"port\":5432,\"database\":\"platform\",\"sslmode\":\"verify-full\"},{\"host\":\"localhost\",\"port\":5432,\"database\":\"origen\",\"sslmode\":\"disable\"}]";
        var p=new PoliticaDestinosPostgres(new ObjectMapper(),t,false,"jdbc:postgresql://127.0.0.1:5432/platform");
        assertThrows(ConexionFuenteException.class,()->p.exigir(new DestinoConexion("127.0.0.1",5432,"platform","verify-full")));
        assertThrows(ConexionFuenteException.class,()->p.exigir(new DestinoConexion("localhost",5432,"origen","disable")));
    }
    @Test void tipoNativoDesconocidoNoSeInventaALeerDatos() {
        assertEquals(CampoDatos.TipoLogico.UNKNOWN,ExtractorMetadatosPostgres.tipo("jsonb","U"));
        assertEquals(CampoDatos.TipoLogico.UNKNOWN,ExtractorMetadatosPostgres.tipo("bytea","U"));
        assertEquals(CampoDatos.TipoLogico.ARRAY,ExtractorMetadatosPostgres.tipo("_int4","A"));
        assertEquals(CampoDatos.TipoLogico.DATETIME,ExtractorMetadatosPostgres.tipo("timestamptz","D"));
    }
    @Test void mysqlUsaSuPropiaListaYSoloAdmiteTlsVerificadoOLoopbackLocal(){
        var d=new DestinoConexion("db.example.test",3306,"ventas","verify-full");
        String targets="[{\"host\":\"db.example.test\",\"port\":3306,\"database\":\"ventas\",\"sslmode\":\"verify-full\"},{\"host\":\"127.0.0.1\",\"port\":3306,\"database\":\"ventas\",\"sslmode\":\"disable\"}]";
        var pg=new PoliticaDestinosPostgres(new ObjectMapper(),targets,true,"jdbc:postgresql://localhost:5432/platform");
        var politica=new PoliticaDestinosFuentes(new PoliticaDestinosPostgres(new ObjectMapper(),"[]",true,"jdbc:postgresql://localhost:5432/platform"),new PoliticaDestinosMysql(new ObjectMapper(),targets,false));
        assertDoesNotThrow(()->politica.exigir(FuenteDatos.Tipo.MYSQL,d));
        assertThrows(ConexionFuenteException.class,()->politica.exigir(FuenteDatos.Tipo.POSTGRESQL,d));
        assertThrows(ConexionFuenteException.class,()->politica.exigir(FuenteDatos.Tipo.MYSQL,new DestinoConexion("127.0.0.1",3306,"ventas","disable")));
        assertThrows(ConexionFuenteException.class,()->politica.exigir(FuenteDatos.Tipo.CSV,d));
        assertDoesNotThrow(()->pg.exigir(d));
        var local=new PoliticaDestinosMysql(new ObjectMapper(),targets,true);
        assertDoesNotThrow(()->local.exigir(new DestinoConexion("127.0.0.1",3306,"ventas","disable")));
        assertThrows(IllegalStateException.class,()->new PoliticaDestinosMysql(new ObjectMapper(),"{}",false));
    }
    @Test void urlMysqlCodificaBase(){
        assertEquals("jdbc:mysql://db.example.test:3306/ventas%3Fa%3Db",AccesoFuentesProtegido.urlMysql(new DestinoConexion("db.example.test",3306,"ventas?a=b","verify-full")));
    }
    @Test void tiposMysqlSeMapeanSinLeerDatos(){
        assertEquals(CampoDatos.TipoLogico.BOOLEAN,ExtractorMetadatosMysql.tipo("tinyint","tinyint(1)"));
        assertEquals(CampoDatos.TipoLogico.INTEGER,ExtractorMetadatosMysql.tipo("bigint","bigint unsigned"));
        assertEquals(CampoDatos.TipoLogico.NUMBER,ExtractorMetadatosMysql.tipo("decimal","decimal(10,2)"));
        assertEquals(CampoDatos.TipoLogico.DATETIME,ExtractorMetadatosMysql.tipo("timestamp","timestamp"));
        assertEquals(CampoDatos.TipoLogico.STRING,ExtractorMetadatosMysql.tipo("enum","enum('a','b')"));
        assertEquals(CampoDatos.TipoLogico.UNKNOWN,ExtractorMetadatosMysql.tipo("json","json"));
        assertEquals(CampoDatos.TipoLogico.UNKNOWN,ExtractorMetadatosMysql.tipo("blob","blob"));
    }
}

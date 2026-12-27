package org.dataanaliticsent.Catalogo.internal.infraestructura;

import java.io.StringReader;
import org.dataanaliticsent.Catalogo.CsvException;
import org.dataanaliticsent.Catalogo.internal.dominio.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.dataanaliticsent.Catalogo.internal.dominio.CampoDatos.TipoLogico.*;

class InferidorCsvTests {
    private EsquemaCsv parse(String csv){return new InferidorCsv().analizar(new StringReader(csv),",");}
    @Test void bomComillasEscapadasDelimitadorYMultilinea() {
        var s=parse("\ufeffid,nota\r\n1,\"dos, columnas\"\r\n2,\"línea\ncon \"\"comillas\"\"\"\r\n");
        assertEquals(2,s.sampledRows());assertTrue(s.sampleComplete());assertEquals("id",s.columnas().getFirst().name());
        assertEquals(INTEGER,s.columnas().getFirst().type());assertEquals(STRING,s.columnas().get(1).type());
        assertEquals(BOOLEAN,new InferidorCsv().analizar(new StringReader("id;ok\n1;true"),";").columnas().get(1).type());
    }
    @Test void tiposMixtosNumericosFechasYVaciosSinNormalizarValores() {
        var s=parse("a,b,c,d,e,f,g,h,i\n1,1,true,2026-11-21,2026-11-21T12:00:00Z,,001,null,1\n2,2.5,false,2026-11-22,2026-11-21T12:00:01Z,,002,null,texto\n");
        assertEquals(java.util.List.of(INTEGER,NUMBER,BOOLEAN,DATE,DATETIME,UNKNOWN,STRING,STRING,MIXED),s.columnas().stream().map(EsquemaCsv.Columna::type).toList());
        assertEquals(true,s.columnas().get(5).nullable());assertEquals(false,s.columnas().getFirst().nullable());
    }
    @Test void soloCabeceraEsDatasetVacioValidoSinAfirmarNulabilidad() {
        var s=parse("id,nombre\n");assertEquals(0,s.sampledRows());assertTrue(s.sampleComplete());
        assertTrue(s.columnas().stream().allMatch(c->c.type()==UNKNOWN&&c.nullable()==null));
    }
    @Test void rechazaCabecerasVaciasDuplicadasNormalizadasControlesYAnchoDistinto() {
        for(String input:java.util.List.of("","\n","id,id\n1,2","e\u0301,é\n1,2","a, \n1,2","a,\"b\nc\"\n1,2","a,b\n1","a,b\n1,2,3","a\n\"sin cierre","a\n\"x\"contenido","a\n\u0000"))
            assertThrows(CsvException.class,()->parse(input));
    }
    @Test void muestraAcotadaNoCertificaRestoYNoAfirmaNoNulabilidad() {
        String csv="id\n"+"1\n".repeat(1000)+"texto\n";
        var s=parse(csv);assertEquals(1000,s.sampledRows());assertFalse(s.sampleComplete());
        assertEquals(INTEGER,s.columnas().getFirst().type());assertNull(s.columnas().getFirst().nullable());
        assertTrue(parse("id\n"+"1\n".repeat(1000)).sampleComplete());
    }
    @Test void limitesDeCampoColumnasYCaracteresDeMuestra() {
        assertEquals(CsvException.Codigo.SAMPLE_LIMIT,assertThrows(CsvException.class,()->parse("col\n"+"x".repeat(16385))).codigo());
        assertThrows(CsvException.class,()->parse(String.join(",",java.util.stream.IntStream.range(0,257).mapToObj(i->"c"+i).toList())));
        String many="col\n"+("x".repeat(16000)+"\n").repeat(150);
        assertEquals(CsvException.Codigo.SAMPLE_LIMIT,assertThrows(CsvException.class,()->parse(many)).codigo());
    }
    @Test void noEvaluaFormulasNiConvierteIdentificadoresLargos() {
        var s=parse("formula,id\n=SUM(A1:A2),9999999999999999999999999\n");
        assertTrue(s.columnas().stream().allMatch(c->c.type()==STRING));
    }
}

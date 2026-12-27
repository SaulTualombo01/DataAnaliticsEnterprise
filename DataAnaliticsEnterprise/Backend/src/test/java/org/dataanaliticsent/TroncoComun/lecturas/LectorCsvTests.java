package org.dataanaliticsent.TroncoComun.lecturas;

import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.dataanaliticsent.TroncoComun.lecturas.LecturasApi.*;
import org.dataanaliticsent.TroncoComun.lecturas.internal.infraestructura.LectorCsvAcotado;
import org.dataanaliticsent.TroncoComun.lecturas.internal.dominio.CodecRawCells;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class LectorCsvTests {
    final UUID p=UUID.randomUUID(),s=UUID.randomUUID(),a=UUID.randomUUID(),v=UUID.randomUUID(),f1=UUID.randomUUID(),f2=UUID.randomUUID();
    ProveedorOrigenLectura.Origen origin(String delimiter){return new ProveedorOrigenLectura.Origen(UUID.randomUUID(),p,s,a,v,1,UUID.randomUUID(),"0".repeat(64),100,delimiter,List.of(new ProveedorOrigenLectura.Columna(f1,"id",1),new ProveedorOrigenLectura.Columna(f2,"valor",2)));}
    Solicitud request(int rows,int bytes){return new Solicitud(a,v,List.of(f2,f1),"live",rows,bytes,60000);}
    @Test void conservaOrdenProyectadoDuplicadosVaciosLiteralNullYMultilinea(){
        var r=new LectorCsvAcotado().leer(new StringReader("\ufeff\"id\",valor\n001,\"José\n😀\"\n001,\n2,null\n"),origin(","),request(100,1048576),Long.MAX_VALUE);
        assertNull(r.partialReason());assertEquals(3,r.records().size());assertEquals(f2,r.records().getFirst().values().getFirst().field_id());
        assertEquals("José\n😀",r.records().getFirst().values().getFirst().raw_value());assertEquals("001",r.records().getFirst().values().get(1).raw_value());
        assertEquals("",r.records().get(1).values().getFirst().raw_value());assertEquals(EstadoCelda.VALUE,r.records().get(1).values().getFirst().state());assertEquals("null",r.records().get(2).values().getFirst().raw_value());
        assertEquals(CodecRawCells.longitud(r.records()),r.bytes());
    }
    @Test void ausenciasNoSeConviertenEnVaciosNiTiposInvalidosSeLimpian(){
        var r=new LectorCsvAcotado().leer(new StringReader("id,valor\n1\n2,invalid_boolean\n"),origin(","),request(100,1048576),Long.MAX_VALUE);
        assertEquals(EstadoCelda.MISSING,r.records().getFirst().values().getFirst().state());assertNull(r.records().getFirst().values().getFirst().raw_value());assertEquals("invalid_boolean",r.records().get(1).values().getFirst().raw_value());
    }
    @Test void limiteExactoDeFilasCompletaSoloSiNoHayMas(){
        var parser=new LectorCsvAcotado();var complete=parser.leer(new StringReader("id,valor\n1,A\n"),origin(","),request(1,1048576),Long.MAX_VALUE);
        assertNull(complete.partialReason());var partial=parser.leer(new StringReader("id,valor\n1,A\n2,B\n"),origin(","),request(1,1048576),Long.MAX_VALUE);assertEquals("ROW_LIMIT",partial.partialReason());assertEquals(1,partial.records().size());
    }
    @Test void limiteBytesCuentaCorchetesComasYUtf8SinPublicarFilaQueNoCabe(){
        var parser=new LectorCsvAcotado();String text="id,valor\n1,José\n2,otro\n";var first=parser.leer(new StringReader(text),origin(","),request(1,1048576),Long.MAX_VALUE);
        var r=parser.leer(new StringReader(text),origin(","),request(10,(int)first.bytes()),Long.MAX_VALUE);assertEquals("BYTE_LIMIT",r.partialReason());assertEquals(1,r.records().size());assertEquals(first.bytes(),r.bytes());
        assertEquals(0,parser.leer(new StringReader(text),origin(","),request(10,2),Long.MAX_VALUE).records().size());
    }
    @Test void vacioConCabeceraCompletaPeroMalaCabeceraNo(){
        var parser=new LectorCsvAcotado();var empty=parser.leer(new StringReader("id,valor\n"),origin(","),request(10,1000),Long.MAX_VALUE);assertNull(empty.partialReason());assertEquals(2,empty.bytes());assertTrue(empty.records().isEmpty());
        assertEquals("SOURCE_INCOMPLETE",parser.leer(new StringReader("id,otro\n"),origin(","),request(10,1000),Long.MAX_VALUE).partialReason());
    }
    @Test void sintaxisRotaYColumnasExtraReportanParcialSinReparar(){
        var parser=new LectorCsvAcotado();for(String tail:List.of("2,\"incompleto","2,B,extra")){
            var r=parser.leer(new StringReader("id,valor\n1,A\n"+tail),origin(","),request(10,1048576),Long.MAX_VALUE);assertEquals("SOURCE_INCOMPLETE",r.partialReason());assertEquals(1,r.records().size());
        }
    }
    @Test void presupuestoVencidoSeDetectaDuranteParseo(){
        assertThrows(ProveedorOrigenLectura.TiempoAgotado.class,()->new LectorCsvAcotado().leer(new StringReader("id,valor\n1,A"),origin(","),request(10,1000),System.nanoTime()-1));
    }
    @Test void codecNormativoNoEscapaUnicodeYNuncaIncluyeValoresEnToString(){
        var row=new Fila(1,List.of(new Celda(f1,EstadoCelda.VALUE,"José 😀\u001f\n\"\\/")));
        String json=new String(CodecRawCells.fila(row),StandardCharsets.UTF_8);assertTrue(json.contains("José 😀\\u001f\\n\\\"\\\\/"));assertFalse(row.toString().contains("José"));assertFalse(row.values().getFirst().toString().contains("José"));
    }
}

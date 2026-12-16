package org.dataanaliticsent.Catalogo.internal.infraestructura;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.*;
import org.dataanaliticsent.Catalogo.CsvException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class AlmacenCsvLocalTests {
    @TempDir Path dir;
    private org.dataanaliticsent.Catalogo.internal.dominio.ArchivoCsv guardar(AlmacenCsvLocal a,InputStream in){return a.guardar(UUID.randomUUID(),UUID.randomUUID(),UUID.randomUUID(),",",in,Instant.now());}
    private InputStream text(String s){return new ByteArrayInputStream(s.getBytes(StandardCharsets.UTF_8));}
    private long count()throws IOException{try(var list=Files.list(dir)){return list.count();}}
    @Test void archivoPersistidoReabreVerificaHashYSeDescartaSoloElIdGenerado()throws Exception {
        var a=new AlmacenCsvLocal(dir.toString());var f=guardar(a,text("id\n1\n"));assertEquals(5,f.sizeBytes());
        assertEquals(1,a.analizar(f).sampledRows());assertEquals(1,count());a.descartar(f.id());assertEquals(0,count());
    }
    @Test void rechazaCodificacionInvalidaInclusoFueraDeMuestraYLimpia()throws Exception {
        var bytes=("id\n"+"1\n".repeat(1002)).getBytes(StandardCharsets.UTF_8);var invalid=java.util.Arrays.copyOf(bytes,bytes.length+1);invalid[invalid.length-1]=(byte)0xff;
        assertThrows(CsvException.class,()->guardar(new AlmacenCsvLocal(dir.toString()),new ByteArrayInputStream(invalid)));assertEquals(0,count());
    }
    @Test void tamperingMismoTamanoSeDetectaSinExponerContenido()throws Exception {
        var a=new AlmacenCsvLocal(dir.toString());var f=guardar(a,text("id\n1\n"));Files.writeString(dir.resolve(f.id()+".csv"),"id\n2\n");
        var error=assertThrows(CsvException.class,()->a.analizar(f));assertEquals(CsvException.Codigo.INTEGRITY,error.codigo());assertNull(error.getCause());
    }
    @Test void cargaDemasiadoGrandeYFalloDeStreamNoDejanArchivos()throws Exception {
        var a=new AlmacenCsvLocal(dir.toString());
        InputStream many=new InputStream(){long remaining=AlmacenCsvLocal.MAX_BYTES+1;public int read(){return remaining-->0?'x':-1;}};
        assertEquals(CsvException.Codigo.TOO_LARGE,assertThrows(CsvException.class,()->guardar(a,many)).codigo());
        assertEquals(0,count());
        assertThrows(CsvException.class,()->guardar(a,new InputStream(){public int read()throws IOException{throw new IOException("NO_EXPONER");}}));assertEquals(0,count());
    }
    @Test void sinDirectorioAbsolutoExistenteElRestoDeLaAplicacionPuedeArrancar() {
        for(String root:java.util.List.of("","relativo",dir.resolve("ausente").toString()))
            assertEquals(CsvException.Codigo.STORAGE_UNAVAILABLE,assertThrows(CsvException.class,()->guardar(new AlmacenCsvLocal(root),text("id\n1"))).codigo());
    }
    @Test void dosOperacionesEnVueloRechazanUnaTerceraSinCola()throws Exception {
        var a=new AlmacenCsvLocal(dir.toString());var started=new CountDownLatch(2);var finish=new CountDownLatch(1);
        try(var pool=Executors.newFixedThreadPool(2)) {
            Callable<Object> job=()->guardar(a,new ByteArrayInputStream("id\n1".getBytes(StandardCharsets.UTF_8)){
                boolean waited;
                @Override public synchronized int read(byte[] b,int off,int len){if(!waited){waited=true;started.countDown();try{finish.await(10,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}}return super.read(b,off,len);}
            });
            var one=pool.submit(job);var two=pool.submit(job);
            try{assertTrue(started.await(5,TimeUnit.SECONDS));assertEquals(CsvException.Codigo.BUSY,assertThrows(CsvException.class,()->guardar(a,text("id\n1"))).codigo());}
            finally{finish.countDown();}
            one.get(10,TimeUnit.SECONDS);two.get(10,TimeUnit.SECONDS);
        }
    }
}

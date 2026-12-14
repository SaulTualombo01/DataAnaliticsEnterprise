package org.dataanaliticsent.Catalogo.internal.infraestructura;

import java.io.*;
import java.nio.charset.*;
import java.nio.file.*;
import java.security.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.Semaphore;
import org.dataanaliticsent.Catalogo.CsvException;
import org.dataanaliticsent.Catalogo.internal.dominio.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import static org.dataanaliticsent.Catalogo.CsvException.Codigo.*;

/** Repositorio local de origen; UUID generado en servidor, sin nombres/rutas del cliente. */
@Component
public class AlmacenCsvLocal implements AlmacenCsv {
    public static final long MAX_BYTES=10*1024*1024;
    private final String directory;private final Semaphore slots=new Semaphore(2);
    public AlmacenCsvLocal(@Value("${tic.catalogo.csv.directory:}")String directory){this.directory=directory;}
    private Path root()throws IOException {
        if(directory.isBlank())throw new CsvException(STORAGE_UNAVAILABLE);
        Path p=Path.of(directory).normalize();
        if(!p.isAbsolute()||!Files.isDirectory(p,LinkOption.NOFOLLOW_LINKS)||Files.isSymbolicLink(p))throw new CsvException(STORAGE_UNAVAILABLE);
        if(!p.toRealPath().equals(p))throw new CsvException(STORAGE_UNAVAILABLE);
        return p;
    }
    private static Path path(Path root,UUID id){return root.resolve(id+".csv");}
    private static MessageDigest digest(){try{return MessageDigest.getInstance("SHA-256");}catch(NoSuchAlgorithmException e){throw new IllegalStateException();}}
    private void enter(){if(!slots.tryAcquire())throw new CsvException(BUSY);}
    @Override public ArchivoCsv guardar(UUID id,UUID project,UUID actor,String delimiter,InputStream input,Instant now) {
        InferidorCsv.delimitador(delimiter);enter();Path target=null;boolean created=false;
        try {
            target=path(root(),id);var hash=digest();long bytes=0;
            try(var out=Files.newOutputStream(target,StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE,LinkOption.NOFOLLOW_LINKS)) {
                created=true;byte[] buffer=new byte[8192];int n;
                while((n=input.read(buffer))!=-1) {
                    bytes+=n;if(bytes>MAX_BYTES)throw new CsvException(TOO_LARGE);
                    out.write(buffer,0,n);hash.update(buffer,0,n);
                }
            }
            if(bytes==0)throw new CsvException(INVALID);
            String sha=HexFormat.of().formatHex(hash.digest());
            var schema=leer(target,delimiter,bytes,sha);
            return new ArchivoCsv(id,project,actor,bytes,sha,delimiter,schema.columnas().size(),schema.sampledRows(),schema.sampleComplete(),now);
        }catch(CsvException e){if(created)borrar(target);throw e;}
        catch(IOException|InvalidPathException e){if(created)borrar(target);throw new CsvException(STORAGE_UNAVAILABLE);}
        finally{slots.release();}
    }
    @Override public EsquemaCsv analizar(ArchivoCsv file) {
        enter();try{return leer(path(root(),file.id()),file.delimiter(),file.sizeBytes(),file.sha256());}
        catch(IOException|InvalidPathException e){throw new CsvException(STORAGE_UNAVAILABLE);}
        finally{slots.release();}
    }
    private EsquemaCsv leer(Path p,String delimiter,long expectedSize,String expectedHash)throws IOException {
        if(!Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)||Files.isSymbolicLink(p)||Files.size(p)!=expectedSize)throw new CsvException(INTEGRITY);
        var hash=digest();
        try(var in=new DigestInputStream(new FilterInputStream(Files.newInputStream(p,LinkOption.NOFOLLOW_LINKS)) {
                long count;
                private void contar(int n){if(n>0&&(count+=n)>expectedSize)throw new CsvException(INTEGRITY);}
                @Override public int read()throws IOException{int c=in.read();contar(c<0?0:1);return c;}
                @Override public int read(byte[] b,int off,int len)throws IOException{int n=in.read(b,off,len);contar(n);return n;}
            },hash);
            var reader=new BufferedReader(new InputStreamReader(in,StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)))) {
            var schema=new InferidorCsv().analizar(reader,delimiter);
            if(!HexFormat.of().formatHex(hash.digest()).equals(expectedHash))throw new CsvException(INTEGRITY);
            return schema;
        }
    }
    private static void borrar(Path p){try{Files.deleteIfExists(p);}catch(IOException e){throw new CsvException(STORAGE_UNAVAILABLE);}}
    @Override public <T> T conContenido(ArchivoCsv file,long deadline,java.util.function.Function<Reader,T> operation){
        enter();try{
            Path p=path(root(),file.id());
            if(!Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)||Files.isSymbolicLink(p)||Files.size(p)!=file.sizeBytes())throw new CsvException(INTEGRITY);
            var hash=digest();
            try(var stream=new DigestInputStream(new FilterInputStream(Files.newInputStream(p,LinkOption.NOFOLLOW_LINKS)){
                    long count;
                    private void budget(int n){if(System.nanoTime()>deadline)throw new AlmacenCsv.Caducada();if(n>0&&(count+=n)>file.sizeBytes())throw new CsvException(INTEGRITY);}
                    @Override public int read()throws IOException{budget(0);int v=in.read();budget(v<0?0:1);return v;}
                    @Override public int read(byte[] b,int off,int len)throws IOException{budget(0);int n=in.read(b,off,len);budget(n);return n;}
                },hash);
                var reader=new BufferedReader(new InputStreamReader(stream,StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)))){
                T result=operation.apply(new FilterReader(reader){@Override public void close(){}});
                char[] tail=new char[8192];while(reader.read(tail)!=-1){if(System.nanoTime()>deadline)throw new AlmacenCsv.Caducada();}
                if(!HexFormat.of().formatHex(hash.digest()).equals(file.sha256()))throw new CsvException(INTEGRITY);
                return result;
            }
        }catch(IOException|InvalidPathException e){throw new CsvException(STORAGE_UNAVAILABLE);}
        finally{slots.release();}
    }
    @Override public void descartar(UUID id){try{borrar(path(root(),id));}catch(IOException e){throw new CsvException(STORAGE_UNAVAILABLE);}}
}

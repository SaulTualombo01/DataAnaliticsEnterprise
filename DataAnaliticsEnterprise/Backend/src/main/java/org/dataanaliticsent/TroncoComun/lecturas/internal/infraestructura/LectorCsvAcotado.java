package org.dataanaliticsent.TroncoComun.lecturas.internal.infraestructura;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

import java.io.*;
import java.text.Normalizer;
import java.util.*;
import org.apache.commons.csv.*;
import org.dataanaliticsent.TroncoComun.lecturas.LecturasApi.*;
import org.dataanaliticsent.TroncoComun.lecturas.ProveedorOrigenLectura;
import org.dataanaliticsent.TroncoComun.lecturas.internal.dominio.CodecRawCells;

@ConditionalOnProperty(name="tic.reads.enabled", havingValue="true")
@org.springframework.stereotype.Component
public final class LectorCsvAcotado implements org.dataanaliticsent.TroncoComun.lecturas.internal.dominio.LectorContenidoCsv {
    public Lectura leer(Reader input,ProveedorOrigenLectura.Origen origen,Solicitud request,long deadline){
        var result=new ArrayList<Fila>();long bytes=2;
        var stripped=new PushbackReader(input,1);
        try{int first=stripped.read();if(first>=0&&first!=0xfeff)stripped.unread(first);}catch(IOException e){return new Lectura(List.of(),"SOURCE_INCOMPLETE",2);}
        var guarded=new FilterReader(stripped){int chars;
            private void budget(int n){if(System.nanoTime()>deadline)throw new ProveedorOrigenLectura.TiempoAgotado();if(n>0&&(chars+=n)>2*1024*1024)throw new LimiteRegistro();}
            @Override public int read()throws IOException{budget(0);int c=super.read();budget(c<0?0:1);return c;}
            @Override public int read(char[] b,int off,int len)throws IOException{budget(0);int n=in.read(b,off,Math.min(len,8192));budget(n);return n;}
            @Override public void close(){}
        };
        try(var parser=CSVFormat.RFC4180.builder().setDelimiter(origen.delimiter()).setIgnoreEmptyLines(false).setLenientEof(false).setTrailingData(false).get().parse(guarded)){
            var it=parser.iterator();if(!it.hasNext())return new Lectura(List.of(),"SOURCE_INCOMPLETE",2);
            var header=it.next();
            if(header.size()!=origen.columns().size())return new Lectura(List.of(),"SOURCE_INCOMPLETE",2);
            for(int i=0;i<header.size();i++){
                String name=header.get(i);if(i==0&&name.startsWith("\ufeff"))name=name.substring(1);
                if(!Normalizer.normalize(name,Normalizer.Form.NFC).equals(origen.columns().get(i).name())||origen.columns().get(i).position()!=i+1)return new Lectura(List.of(),"SOURCE_INCOMPLETE",2);
            }
            var byId=new HashMap<UUID,ProveedorOrigenLectura.Columna>();origen.columns().forEach(c->byId.put(c.id(),c));
            guarded.chars=0;
            while(it.hasNext()){
                if(System.nanoTime()>deadline)throw new ProveedorOrigenLectura.TiempoAgotado();
                if(result.size()>=request.max_rows())return new Lectura(result,"ROW_LIMIT",bytes);
                var row=it.next();if(row.size()>header.size())return new Lectura(result,"SOURCE_INCOMPLETE",bytes);
                var cells=new ArrayList<Celda>();
                for(UUID id:request.field_ids()){
                    int pos=byId.get(id).position()-1;
                    if(pos>=row.size())cells.add(new Celda(id,EstadoCelda.MISSING,null));
                    else{String value=row.get(pos);if(value.length()>16384)return new Lectura(result,"SOURCE_INCOMPLETE",bytes);cells.add(new Celda(id,EstadoCelda.VALUE,value));}
                }
                var next=new Fila(result.size()+1L,cells);long size=CodecRawCells.fila(next).length+(result.isEmpty()?0:1);
                if(bytes+size>request.max_bytes())return new Lectura(result,"BYTE_LIMIT",bytes);
                result.add(next);bytes+=size;guarded.chars=0;
            }
            return new Lectura(result,null,bytes);
        }catch(ProveedorOrigenLectura.TiempoAgotado e){throw e;}
        catch(IOException|UncheckedIOException|LimiteRegistro e){return new Lectura(result,"SOURCE_INCOMPLETE",bytes);}
    }
    private static class LimiteRegistro extends RuntimeException{}
}

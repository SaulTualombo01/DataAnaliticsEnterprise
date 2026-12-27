package org.dataanaliticsent.Catalogo.internal.infraestructura;

import java.io.*;
import java.math.BigInteger;
import java.text.Normalizer;
import java.time.*;
import java.util.*;
import org.apache.commons.csv.*;
import org.dataanaliticsent.Catalogo.CsvException;
import org.dataanaliticsent.Catalogo.internal.dominio.*;
import static org.dataanaliticsent.Catalogo.CsvException.Codigo.*;
import static org.dataanaliticsent.Catalogo.internal.dominio.CampoDatos.TipoLogico.*;

/** Agrega tipos en streaming; no retiene ni devuelve muestras de valores. */
public final class InferidorCsv {
    public static final int MAX_ROWS=1000, MAX_COLUMNS=256, MAX_FIELD=16384, MAX_SAMPLE_CHARS=2*1024*1024;
    public static void delimitador(String d) {
        if(d==null||!Set.of(",",";","\t","|").contains(d))throw new CsvException(INVALID);
    }
    public EsquemaCsv analizar(Reader input,String delimiter) {
        delimitador(delimiter);
        var reader=new LecturaAcotada(input);
        var format=CSVFormat.RFC4180.builder().setDelimiter(delimiter).setIgnoreEmptyLines(false)
            .setLenientEof(false).setTrailingData(false).get();
        try(var parser=format.parse(reader)) {
            var rows=parser.iterator();
            if(!rows.hasNext())throw new CsvException(INVALID);
            CSVRecord header=rows.next();
            if(header.size()<1||header.size()>MAX_COLUMNS)throw new CsvException(INVALID);
            var names=new ArrayList<String>();var distinct=new HashSet<String>();
            for(String raw:header) {
                String name=Normalizer.normalize(raw,Normalizer.Form.NFC);
                if(name.isBlank()||name.length()>200||name.codePoints().anyMatch(Character::isISOControl)||!distinct.add(name))throw new CsvException(INVALID);
                names.add(name);
            }
            var types=new CampoDatos.TipoLogico[names.size()];Arrays.fill(types,UNKNOWN);
            boolean[] empty=new boolean[names.size()];int count=0;
            while(count<MAX_ROWS&&rows.hasNext()) {
                var row=rows.next();
                if(row.size()!=names.size())throw new CsvException(INVALID);
                for(int i=0;i<types.length;i++) {
                    String v=row.get(i);
                    if(v.length()>MAX_FIELD)throw new CsvException(SAMPLE_LIMIT);
                    if(v.isEmpty())empty[i]=true;else types[i]=unir(types[i],tipo(v));
                }
                count++;
            }
            // Una fila de lookahead permite distinguir 1000 exactas de una muestra truncada.
            boolean complete=!rows.hasNext();
            reader.sampling=false;
            char[] rest=new char[8192];while(reader.read(rest)!=-1) {} // UTF-8/NUL íntegro, no gramática CSV fuera de muestra.
            var columns=new ArrayList<EsquemaCsv.Columna>();
            for(int i=0;i<names.size();i++)columns.add(new EsquemaCsv.Columna(names.get(i),types[i],empty[i]?Boolean.TRUE:complete&&count>0?Boolean.FALSE:null));
            return new EsquemaCsv(columns,count,complete);
        } catch(CsvException e){throw e;}
        catch(UncheckedIOException|IOException|IllegalArgumentException e){throw new CsvException(INVALID);}
    }
    private static CampoDatos.TipoLogico unir(CampoDatos.TipoLogico a,CampoDatos.TipoLogico b) {
        if(a==UNKNOWN)return b;if(a==b)return a;
        if((a==INTEGER&&b==NUMBER)||(a==NUMBER&&b==INTEGER))return NUMBER;
        return MIXED;
    }
    private static CampoDatos.TipoLogico tipo(String v) {
        if(v.equals("true")||v.equals("false"))return BOOLEAN;
        if(v.length()<=128&&v.matches("-?(0|[1-9][0-9]*)")) {
            return new BigInteger(v).bitLength()<=63?INTEGER:STRING;
        }
        if(v.length()<=128&&v.matches("-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][+-]?[0-9]+)?")&& (v.indexOf('.')>=0||v.indexOf('e')>=0||v.indexOf('E')>=0))return NUMBER;
        try {LocalDate.parse(v);return DATE;}catch(java.time.format.DateTimeParseException ignored){}
        try {OffsetDateTime.parse(v);return DATETIME;}catch(java.time.format.DateTimeParseException ignored){}
        return STRING;
    }
    private static final class LecturaAcotada extends FilterReader {
        boolean sampling=true;boolean first=true;int sampled;
        LecturaAcotada(Reader r){super(r);}
        @Override public int read()throws IOException {
            int c=super.read();
            if(first){first=false;if(c==0xfeff)c=super.read();}
            if(c==0)throw new CsvException(INVALID);
            if(c>=0&&sampling&&++sampled>MAX_SAMPLE_CHARS)throw new CsvException(SAMPLE_LIMIT);
            return c;
        }
        @Override public int read(char[] b,int off,int len)throws IOException {
            if(len==0)return 0;int n=0;
            while(n<len){int c=read();if(c<0)break;b[off+n++]=(char)c;}
            return n==0?-1:n;
        }
    }
}

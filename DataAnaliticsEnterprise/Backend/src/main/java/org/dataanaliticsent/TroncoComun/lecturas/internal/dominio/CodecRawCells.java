package org.dataanaliticsent.TroncoComun.lecturas.internal.dominio;

import java.nio.charset.StandardCharsets;
import java.util.List;
import org.dataanaliticsent.TroncoComun.lecturas.LecturasApi.*;

/** Codec normativo: igual a tools/tc13_codec.py, incluso escapes de controles en minúsculas. */
public final class CodecRawCells {
    private CodecRawCells(){}
    public static byte[] fila(Fila row){
        var b=new StringBuilder("{\"row_number\":").append(row.row_number()).append(",\"values\":[");boolean first=true;
        for(var c:row.values()){
            if(!first)b.append(',');first=false;b.append("{\"field_id\":");string(b,c.field_id().toString());b.append(",\"state\":");string(b,c.state().name());b.append(",\"raw_value\":");
            if(c.raw_value()==null)b.append("null");else string(b,c.raw_value());b.append('}');
        }
        return b.append("]}").toString().getBytes(StandardCharsets.UTF_8);
    }
    public static long longitud(List<Fila> rows){long bytes=2;for(var r:rows)bytes+=fila(r).length;return bytes+Math.max(0,rows.size()-1);}
    private static void string(StringBuilder b,String s){
        b.append('"');final String hex="0123456789abcdef";
        for(int i=0;i<s.length();i++){char c=s.charAt(i);switch(c){
            case '"'->b.append("\\\"");case '\\'->b.append("\\\\");case '\b'->b.append("\\b");case '\f'->b.append("\\f");case '\n'->b.append("\\n");case '\r'->b.append("\\r");case '\t'->b.append("\\t");
            default->{if(c<32)b.append("\\u00").append(hex.charAt(c>>4)).append(hex.charAt(c&15));else b.append(c);}
        }}b.append('"');
    }
}

package org.dataanaliticsent.TroncoComun.lecturas.internal.presentacion;

import java.io.IOException;
import java.util.*;
import jakarta.servlet.http.HttpServletRequest;
import org.dataanaliticsent.TroncoComun.lecturas.LecturasException;
import tools.jackson.core.*;
import tools.jackson.databind.*;
import tools.jackson.databind.json.JsonMapper;
import static org.dataanaliticsent.TroncoComun.lecturas.LecturasException.Codigo.*;

final class JsonLecturas {
    private static final JsonMapper JSON=JsonMapper.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();
    static LecturasException invalid(){return new LecturasException(INVALID);}
    static UUID id(String s){try{var id=UUID.fromString(s);if(!id.toString().equals(s))throw invalid();return id;}catch(IllegalArgumentException|NullPointerException e){throw invalid();}}
    static void query(HttpServletRequest r,Set<String> allowed){if(!allowed.containsAll(r.getParameterMap().keySet())||r.getParameterMap().values().stream().anyMatch(v->v.length!=1))throw invalid();}
    static JsonNode body(HttpServletRequest r,Set<String> fields)throws IOException {
        if(r.getContentType()==null||!r.getContentType().split(";",2)[0].strip().equalsIgnoreCase("application/json"))throw new LecturasException(FORMAT);
        var bytes=r.getInputStream().readNBytes(65537);if(bytes.length>65536)throw new LecturasException(TOO_LARGE);
        try{var n=JSON.readTree(bytes);if(n==null||!n.isObject()||!new HashSet<>(n.propertyNames()).equals(fields))throw invalid();return n;}catch(JacksonException e){throw invalid();}
    }
    static String text(JsonNode n,String key){var v=n.get(key);if(v==null||!v.isString())throw invalid();return v.asString();}
    static int number(JsonNode n,String key){var v=n.get(key);if(v==null||!v.isIntegralNumber()||!v.canConvertToInt())throw invalid();return v.intValue();}
    static List<String> strings(JsonNode n,String key,int max){var v=n.get(key);if(v==null||!v.isArray()||v.isEmpty()||v.size()>max)throw invalid();var list=new ArrayList<String>();for(var x:v){if(!x.isString())throw invalid();list.add(x.asString());}return List.copyOf(list);}
    static int page(HttpServletRequest r,String key,int fallback){try{var v=r.getParameter(key);return v==null?fallback:Integer.parseInt(v);}catch(NumberFormatException e){throw invalid();}}
}

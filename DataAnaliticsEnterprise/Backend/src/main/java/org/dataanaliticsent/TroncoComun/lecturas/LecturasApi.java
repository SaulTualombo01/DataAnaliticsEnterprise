package org.dataanaliticsent.TroncoComun.lecturas;

import java.time.Instant;
import java.util.*;

/** Única entrada de negocio a contenido: identidad de servidor y autorización explícita. */
public interface LecturasApi {
    record Solicitud(UUID asset_id,UUID metadata_version_id,List<UUID> field_ids,String mode,int max_rows,int max_bytes,int timeout_ms){
        public Solicitud{field_ids=field_ids==null?null:List.copyOf(field_ids);}
    }
    enum EstadoCelda { VALUE, NULL, MISSING, PARSE_ERROR }
    record Celda(UUID field_id,EstadoCelda state,String raw_value){@Override public String toString(){return "Celda[field_id="+field_id+", state="+state+"]";}}
    record Fila(long row_number,List<Celda> values){public Fila{values=List.copyOf(values);}@Override public String toString(){return "Fila[row_number="+row_number+", cell_count="+values.size()+"]";}}
    record Alcance(String kind,boolean complete,String partial_reason){}
    record Conteos(int returned_rows,Long expected_rows,long serialized_bytes,Double coverage_ratio){}
    record Recibo(UUID read_id,UUID execution_id,UUID origin_request_id,UUID organization_id,UUID project_id,
        UUID source_id,UUID asset_id,UUID metadata_version_id,List<UUID> field_ids,Instant observed_at,
        String mode,String execution_state,Alcance scope,Conteos counts,Void capture,String representation){
        public Recibo{field_ids=List.copyOf(field_ids);}
    }
    record Resultado(Recibo read,List<Fila> records){public Resultado{records=List.copyOf(records);}}
    Resultado leer(UUID projectId,Solicitud solicitud);
    Optional<Recibo> consultar(UUID projectId,UUID readId);
}

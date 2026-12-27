package org.dataanaliticsent.Catalogo;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Gestión autorizada de metadatos de fuentes. No acepta ni recupera credenciales. */
public interface FuentesApi {
    enum Tipo { POSTGRESQL, MYSQL, CSV, JSON, REST }
    enum Estado { ENABLED, DISABLED, RETIRED }
    enum Transicion { ENABLE, DISABLE, RETIRE }
    record Alta(UUID projectId,String name,Tipo type,Map<String,String> configuration,String reason){}
    record Edicion(UUID projectId,UUID sourceId,String name,Map<String,String> configuration,long expectedRevision,String reason){}
    record Recibo(UUID id,UUID projectId,Estado status,long revision,Instant updatedAt){}
    record Resumen(UUID id,UUID organizationId,UUID projectId,String name,Tipo type,Estado status,
            long revision,Instant createdAt,Instant updatedAt){}
    record Detalle(Resumen source,Map<String,String> configuration){
        public Detalle {configuration=Map.copyOf(configuration);}
    }
    record Pagina(List<Resumen> data,int page,int pageSize,boolean hasNext){
        public Pagina {data=List.copyOf(data);}
    }
    Recibo registrar(Alta solicitud);
    Optional<Detalle> consultar(UUID projectId,UUID sourceId);
    Pagina listar(UUID projectId,Estado estado,String query,int page,int pageSize);
    Recibo editar(Edicion solicitud);
    Recibo cambiarEstado(UUID projectId,UUID sourceId,Transicion transicion,long expectedRevision,String reason);
}

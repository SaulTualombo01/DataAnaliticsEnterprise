package org.dataanaliticsent.TroncoComun.lecturas;

import java.time.Instant;
import java.util.*;

public interface ConcesionesContenidoApi {
    record Alta(UUID assignment_id,String resource_scope,UUID resource_id,List<String> permissions,String reason){}
    record Concesion(UUID id,UUID project_id,UUID assignment_id,String permission_code,String resource_scope,
        UUID resource_id,UUID assigned_by,Instant assigned_at,String status,UUID revoked_by,Instant revoked_at){}
    record Pagina(List<Concesion> data,int page,int page_size,boolean has_next){public Pagina{data=List.copyOf(data);}}
    List<Concesion> conceder(UUID organizationId,UUID projectId,Alta solicitud);
    Pagina listar(UUID organizationId,UUID projectId,UUID assignmentId,int page,int pageSize);
    void revocar(UUID organizationId,UUID projectId,UUID grantId,String reason);
}

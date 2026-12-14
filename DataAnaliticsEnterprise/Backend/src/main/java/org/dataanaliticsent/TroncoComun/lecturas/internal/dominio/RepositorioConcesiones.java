package org.dataanaliticsent.TroncoComun.lecturas.internal.dominio;

import java.util.*;
import org.dataanaliticsent.TroncoComun.lecturas.ConcesionesContenidoApi.Concesion;

public interface RepositorioConcesiones {
    record Asignacion(UUID userId,boolean active){}
    void bloquear();
    boolean proyecto(UUID org,UUID project,boolean active);
    Optional<Asignacion> asignacion(UUID project,UUID assignment);
    boolean cubre(UUID assignment,UUID source,UUID asset);
    void insertar(Concesion grant,UUID sourceId);
    List<Concesion> listar(UUID project,UUID assignment,int limit,long offset);
    Optional<Concesion> buscar(UUID project,UUID grant);
    void revocar(Concesion grant,UUID actor,java.time.Instant now);
    void auditar(UUID actor,UUID project,UUID grant,String action,String reason);
}

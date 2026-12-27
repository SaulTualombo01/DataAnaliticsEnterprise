package org.dataanaliticsent.TroncoComun.lecturas;

import java.io.Reader;
import java.util.*;
import java.util.function.Function;

/** SPI de confianza del propietario; consumidores usan LecturasApi, no este conector. */
public interface ProveedorOrigenLectura {
    record Columna(UUID id,String name,int position){}
    record Origen(UUID organizationId,UUID projectId,UUID sourceId,UUID assetId,UUID metadataVersionId,
        long sourceRevision,UUID fileId,String sha256,long sizeBytes,String delimiter,List<Columna> columns){
        public Origen{columns=List.copyOf(columns);}
    }
    Origen resolver(UUID project,UUID asset,UUID version,List<UUID> selectedFields);
    <T> T conContenido(Origen origen,long deadlineNanos,Function<Reader,T> operacion);
    void validar(Origen origen);
    class TiempoAgotado extends RuntimeException {public TiempoAgotado(){super("Tiempo de lectura agotado");}}
    class OrigenNoVerificado extends RuntimeException {public OrigenNoVerificado(){super("Origen no verificado");}}
}

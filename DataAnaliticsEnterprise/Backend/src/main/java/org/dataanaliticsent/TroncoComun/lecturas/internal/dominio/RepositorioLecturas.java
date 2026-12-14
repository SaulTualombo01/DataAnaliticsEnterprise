package org.dataanaliticsent.TroncoComun.lecturas.internal.dominio;

import java.util.*;
import org.dataanaliticsent.TroncoComun.lecturas.LecturasApi.Recibo;

public interface RepositorioLecturas {
    void bloquear();
    long contar(UUID project,java.time.Instant desde);
    void guardar(UUID actor,Recibo recibo);
    Optional<Recibo> buscar(UUID project,UUID readId);
}

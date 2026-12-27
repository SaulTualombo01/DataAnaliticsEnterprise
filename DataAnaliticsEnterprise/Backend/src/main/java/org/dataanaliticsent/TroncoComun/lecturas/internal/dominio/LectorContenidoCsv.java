package org.dataanaliticsent.TroncoComun.lecturas.internal.dominio;

import java.io.Reader;
import java.util.List;
import org.dataanaliticsent.TroncoComun.lecturas.LecturasApi.*;
import org.dataanaliticsent.TroncoComun.lecturas.ProveedorOrigenLectura;

public interface LectorContenidoCsv {
    record Lectura(List<Fila> records,String partialReason,long bytes){public Lectura{records=List.copyOf(records);}}
    Lectura leer(Reader input,ProveedorOrigenLectura.Origen origen,Solicitud request,long deadline);
}

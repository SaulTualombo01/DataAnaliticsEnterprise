package org.dataanaliticsent.TroncoComun.lecturas.internal.aplicacion;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

import java.util.UUID;
import org.dataanaliticsent.TroncoComun.autorizacion.*;
import org.dataanaliticsent.TroncoComun.lecturas.*;
import org.dataanaliticsent.TroncoComun.lecturas.LecturasApi.Recibo;
import org.dataanaliticsent.TroncoComun.lecturas.internal.dominio.RepositorioLecturas;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@ConditionalOnProperty(name="tic.reads.enabled", havingValue="true")
@Service
public class PublicadorLecturas {
    private final RepositorioLecturas datos;private final AutorizacionApi permisos;
    private final LimitesLecturas limites;
    public PublicadorLecturas(RepositorioLecturas datos,AutorizacionApi permisos,LimitesLecturas limites){this.datos=datos;this.permisos=permisos;this.limites=limites;}
    @Transactional public void publicar(UUID actor,ProveedorOrigenLectura proveedor,ProveedorOrigenLectura.Origen origen,Recibo r){
        datos.bloquear();
        for(String p:java.util.List.of("tc13.reads.create","tc13.content.read"))permisos.exigir(actor,SolicitudAcceso.recurso(p,r.project_id(),SolicitudAcceso.TipoRecurso.ASSET,r.asset_id()));
        proveedor.validar(origen);
        if(datos.contar(r.project_id(),r.observed_at().minus(LimitesLecturas.VENTANA_RECIBOS))>=limites.getMaxReceiptsPerProject())throw new LecturasException(LecturasException.Codigo.QUOTA);
        datos.guardar(actor,r);
    }
}

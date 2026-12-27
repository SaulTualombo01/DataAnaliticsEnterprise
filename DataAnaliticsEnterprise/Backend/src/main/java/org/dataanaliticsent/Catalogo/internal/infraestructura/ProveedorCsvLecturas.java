package org.dataanaliticsent.Catalogo.internal.infraestructura;

import java.io.Reader;
import java.util.*;
import java.util.function.Function;
import org.dataanaliticsent.Catalogo.CsvException;
import org.dataanaliticsent.Catalogo.internal.dominio.*;
import org.dataanaliticsent.TroncoComun.autorizacion.*;
import org.dataanaliticsent.TroncoComun.identidad.IdentidadActualApi;
import org.dataanaliticsent.TroncoComun.lecturas.*;
import org.springframework.stereotype.Component;
import static org.dataanaliticsent.TroncoComun.lecturas.LecturasException.Codigo.*;

@Component
public class ProveedorCsvLecturas implements ProveedorOrigenLectura {
    private final RepositorioCatalogo catalogo;private final RepositorioCsv archivos;private final AlmacenCsv almacen;
    private final IdentidadActualApi identidad;private final AutorizacionApi permisos;
    public ProveedorCsvLecturas(RepositorioCatalogo catalogo,RepositorioCsv archivos,AlmacenCsv almacen,IdentidadActualApi identidad,AutorizacionApi permisos){this.catalogo=catalogo;this.archivos=archivos;this.almacen=almacen;this.identidad=identidad;this.permisos=permisos;}
    private void autorizar(UUID p,UUID a){UUID u=identidad.usuarioId();for(String permiso:List.of("tc13.reads.create","tc13.content.read"))permisos.exigir(u,SolicitudAcceso.recurso(permiso,p,SolicitudAcceso.TipoRecurso.ASSET,a));}
    @Override public Origen resolver(UUID project,UUID asset,UUID version,List<UUID> selected){
        autorizar(project,asset);
        var a=catalogo.buscarActivo(project,asset).orElseThrow(()->new LecturasException(NOT_FOUND));
        if(a.kind()!=ActivoDatos.Tipo.CSV_DATASET)throw new LecturasException(UNSUPPORTED_CONNECTOR);
        if(a.status()!=ActivoDatos.Estado.ACTIVE||!a.metadataVersionId().equals(version))throw new LecturasException(STALE_METADATA);
        var state=catalogo.consultarVersion(project,asset,version).orElseThrow(()->new LecturasException(STALE_METADATA));
        var fields=state.campos().stream().filter(c->c.status()==CampoDatos.Estado.ACTIVE).sorted(Comparator.comparingInt(CampoDatos::position)).toList();
        if(!fields.stream().map(CampoDatos::id).toList().containsAll(selected))throw new LecturasException(INVALID);
        var f=catalogo.buscarFuente(project,a.sourceId()).orElseThrow(()->new LecturasException(NOT_FOUND));
        if(f.type()!=FuenteDatos.Tipo.CSV||f.status()!=FuenteDatos.Estado.ENABLED)throw new LecturasException(SOURCE_DISABLED);
        UUID file;try{file=UUID.fromString(f.configuration().get("file_ref"));}catch(RuntimeException e){throw new LecturasException(STALE_METADATA);}
        var stored=archivos.archivo(project,file).orElseThrow(()->new LecturasException(NOT_FOUND));
        if(!a.originObjectPath().equals("file:"+file)||!stored.delimiter().equals(f.configuration().get("delimiter")))throw new LecturasException(STALE_METADATA);
        return new Origen(catalogo.organizacionDelProyecto(project),project,f.id(),asset,version,f.revision(),file,stored.sha256(),stored.sizeBytes(),stored.delimiter(),fields.stream().map(c->new Columna(c.id(),c.name(),c.position())).toList());
    }
    @Override public void validar(Origen o){
        autorizar(o.projectId(),o.assetId());
        // La SPI tampoco confía en un snapshot ensamblado por el llamador: todos
        // sus vínculos deben coincidir con las referencias derivadas del catálogo.
        try{
            var actual=resolver(o.projectId(),o.assetId(),o.metadataVersionId(),o.columns().stream().map(Columna::id).toList());
            if(!actual.equals(o))throw new LecturasException(SOURCE_CHANGED);
        }catch(LecturasException e){throw new LecturasException(SOURCE_CHANGED);}
    }
    @Override public <T> T conContenido(Origen o,long deadline,Function<Reader,T> operation){
        validar(o);var file=archivos.archivo(o.projectId(),o.fileId()).orElseThrow(()->new LecturasException(NOT_FOUND));
        if(!file.sha256().equals(o.sha256())||file.sizeBytes()!=o.sizeBytes())throw new LecturasException(SOURCE_CHANGED);
        try{return almacen.conContenido(file,deadline,operation);}
        catch(AlmacenCsv.Caducada e){throw new TiempoAgotado();}
        catch(CsvException e){if(e.codigo()==CsvException.Codigo.BUSY)throw new LecturasException(BUSY);throw new OrigenNoVerificado();}
    }
}

package org.dataanaliticsent.Catalogo.internal.aplicacion;

import java.io.InputStream;
import java.time.Clock;
import java.util.*;
import org.dataanaliticsent.Catalogo.*;
import org.dataanaliticsent.Catalogo.internal.dominio.*;
import org.dataanaliticsent.TroncoComun.autorizacion.*;
import org.dataanaliticsent.TroncoComun.identidad.IdentidadActualApi;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import static org.dataanaliticsent.Catalogo.CsvException.Codigo.*;

@Service
@Transactional(propagation=Propagation.NOT_SUPPORTED)
public class ServicioCsv implements CsvApi {
    private final IdentidadActualApi identidad;private final AutorizacionApi permisos;
    private final RepositorioFuentes fuentes;private final RepositorioCsv datos;
    private final AlmacenCsv almacen;private final PublicadorCsv publicador;private final Clock clock;
    public ServicioCsv(IdentidadActualApi identidad,AutorizacionApi permisos,RepositorioFuentes fuentes,
        RepositorioCsv datos,AlmacenCsv almacen,PublicadorCsv publicador,Clock clock) {
        this.identidad=identidad;this.permisos=permisos;this.fuentes=fuentes;this.datos=datos;
        this.almacen=almacen;this.publicador=publicador;this.clock=clock;
    }
    @Override public Archivo cargar(UUID project,String delimiter,InputStream input) {
        if(project==null||input==null)throw new CsvException(INVALID);
        UUID actor=identidad.usuarioId();permisos.exigir(actor,SolicitudAcceso.proyecto("m1.sources.create",project));
        UUID id=UUID.randomUUID();var file=almacen.guardar(id,project,actor,delimiter,input,clock.instant());
        try{publicador.registrar(file,actor);}
        catch(RuntimeException e){
            // Un fallo de commit puede tener resultado incierto. Nunca borrar un
            // archivo registrado ni asumir rollback si la base no puede confirmarlo.
            try{if(datos.archivo(project,id).isEmpty())almacen.descartar(id);}
            catch(RuntimeException cleanup){org.slf4j.LoggerFactory.getLogger(ServicioCsv.class).warn("CSV requiere conciliación de almacenamiento; file_id={}",id);}
            throw e;
        }
        return new Archivo(file.id(),project,file.sizeBytes(),file.sha256(),"utf-8",file.delimiter(),
            file.columnCount(),file.sampledRows(),file.sampleComplete(),file.createdAt());
    }
    @Override public Descubrimiento descubrir(UUID project,UUID source,long revision) {
        if(project==null||source==null||revision<0)throw new CsvException(INVALID);
        UUID actor=identidad.usuarioId();var request=SolicitudAcceso.recurso("m1.discovery.execute",project,SolicitudAcceso.TipoRecurso.SOURCE,source);
        permisos.exigir(actor,request);
        var f=fuentes.buscar(project,source,false).orElseThrow(()->new CsvException(NOT_FOUND)).fuente();
        if(f.revision()!=revision)throw new CsvException(REVISION);
        if(f.type()!=FuenteDatos.Tipo.CSV||f.status()!=FuenteDatos.Estado.ENABLED)throw new CsvException(SOURCE_STATE);
        UUID fileId;try{fileId=UUID.fromString(f.configuration().get("file_ref"));}catch(RuntimeException e){throw new CsvException(INVALID);}
        var file=datos.archivo(project,fileId).orElseThrow(()->new CsvException(NOT_FOUND));
        if(!file.delimiter().equals(f.configuration().get("delimiter")))throw new CsvException(INVALID);
        var schema=almacen.analizar(file);
        return publicador.publicar(actor,f,file,schema);
    }
}

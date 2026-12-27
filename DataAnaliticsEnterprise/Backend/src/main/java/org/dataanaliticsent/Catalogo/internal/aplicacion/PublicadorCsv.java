package org.dataanaliticsent.Catalogo.internal.aplicacion;

import java.time.Clock;
import java.util.*;
import org.dataanaliticsent.Catalogo.*;
import org.dataanaliticsent.Catalogo.internal.dominio.*;
import org.dataanaliticsent.TroncoComun.autorizacion.*;
import org.dataanaliticsent.TroncoComun.errores.CorrelacionOperacionApi;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import static org.dataanaliticsent.Catalogo.CsvException.Codigo.*;

@Service
@Transactional
public class PublicadorCsv {
    private final RepositorioFuentes fuentes;private final RepositorioCsv datos;
    private final RepositorioCatalogo catalogo;private final AutorizacionApi permisos;
    private final CorrelacionOperacionApi correlacion;private final Clock clock;
    public PublicadorCsv(RepositorioFuentes fuentes,RepositorioCsv datos,RepositorioCatalogo catalogo,
        AutorizacionApi permisos,CorrelacionOperacionApi correlacion,Clock clock) {
        this.fuentes=fuentes;this.datos=datos;this.catalogo=catalogo;this.permisos=permisos;this.correlacion=correlacion;this.clock=clock;
    }
    public void registrar(ArchivoCsv file,UUID actor) {
        fuentes.bloquearAdministracion();
        permisos.exigir(actor,SolicitudAcceso.proyecto("m1.sources.create",file.projectId()));
        datos.registrar(file);
    }
    public CsvApi.Descubrimiento publicar(UUID actor,FuenteDatos expected,ArchivoCsv file,EsquemaCsv schema) {
        fuentes.bloquearAdministracion();
        permisos.exigir(actor,SolicitudAcceso.recurso("m1.discovery.execute",expected.projectId(),SolicitudAcceso.TipoRecurso.SOURCE,expected.id()));
        var actual=fuentes.buscar(expected.projectId(),expected.id(),true).orElseThrow(()->new CsvException(NOT_FOUND)).fuente();
        if(!actual.equals(expected))throw new CsvException(REVISION);
        var now=clock.instant();UUID execution=UUID.randomUUID();
        var existing=datos.dataset(expected.projectId(),expected.id());
        EstadoCatalogo state;
        if(existing.isPresent()) {
            state=existing.get();
            if(state.activo().status()!=ActivoDatos.Estado.ACTIVE||state.activo().structureOrigin()!=ActivoDatos.Origen.INFERRED||
                !state.activo().originObjectPath().equals("file:"+file.id())||state.campos().size()!=schema.columnas().size())throw new CsvException(STRUCTURE_CONFLICT);
            for(int i=0;i<schema.columnas().size();i++) {
                var col=schema.columnas().get(i);var field=state.campos().get(i);
                if(!field.name().equals(col.name())||!field.path().equals(col.name())||field.position()!=i+1||field.status()!=CampoDatos.Estado.ACTIVE||
                    !"csv:text".equals(field.nativeType())||field.logicalType()!=col.type()||!Objects.equals(field.nullable(),col.nullable()))throw new CsvException(STRUCTURE_CONFLICT);
            }
        } else {
            UUID asset=UUID.randomUUID(),version=UUID.randomUUID();
            var a=new ActivoDatos(asset,expected.projectId(),expected.id(),expected.name(),ActivoDatos.Tipo.CSV_DATASET,
                null,"file:"+file.id(),ActivoDatos.Estado.ACTIVE,ActivoDatos.Origen.INFERRED,null,List.of(),version,now,now,0);
            var fields=new ArrayList<CampoDatos>();
            for(var col:schema.columnas())fields.add(new CampoDatos(UUID.randomUUID(),expected.projectId(),asset,
                col.name(),col.name(),fields.size()+1,"csv:text",col.type(),col.nullable(),null,List.of(),CampoDatos.Estado.ACTIVE));
            state=new EstadoCatalogo(a,fields,List.of());
            catalogo.registrarActivo(state,actor,correlacion.actual());
        }
        datos.completar(expected,state,file,schema,actor,execution,correlacion.actual(),now,existing.isEmpty());
        return new CsvApi.Descubrimiento(execution,expected.projectId(),expected.id(),expected.revision(),state.activo().id(),
            state.activo().metadataVersionId(),existing.isEmpty()?"CREATED":"UNCHANGED",state.campos().size(),schema.sampledRows(),schema.sampleComplete(),now);
    }
}

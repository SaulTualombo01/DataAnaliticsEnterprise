package org.dataanaliticsent.Catalogo;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.dataanaliticsent.Catalogo.DescubrimientoPostgresApi.Cambio;
import org.dataanaliticsent.Catalogo.internal.dominio.*;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ReconciliacionCatalogoTests {
    private final UUID project=UUID.randomUUID(),source=UUID.randomUUID();
    private final Instant antes=Instant.parse("2026-12-01T10:00:00Z"),ahora=Instant.parse("2026-12-21T10:00:00Z");

    private ActivoDatos activo(UUID id,String name,UUID version,String descripcion,long revision) {
        return new ActivoDatos(id,project,source,name,ActivoDatos.Tipo.TABLE,"ventas",name,ActivoDatos.Estado.ACTIVE,
                ActivoDatos.Origen.DECLARED,descripcion,descripcion==null?List.of():List.of("sinónimo"),version,antes,antes,revision);
    }
    private CampoDatos campo(UUID asset,String name,int position,String type,String descripcion) {
        return new CampoDatos(UUID.randomUUID(),project,asset,name,name,position,type,CampoDatos.TipoLogico.INTEGER,false,
                descripcion,List.of(),CampoDatos.Estado.ACTIVE);
    }
    private EstadoCatalogo nuevo(String name,String... columnas) {
        UUID id=UUID.randomUUID();
        var campos=new java.util.ArrayList<CampoDatos>();
        for(int i=0;i<columnas.length;i++)campos.add(campo(id,columnas[i],i+1,"integer",null));
        return new EstadoCatalogo(activo(id,name,UUID.randomUUID(),null,0),campos,List.of());
    }
    private EstadoCatalogo vigente(String name,String... columnas) {
        UUID id=UUID.randomUUID();
        var campos=new java.util.ArrayList<CampoDatos>();
        for(int i=0;i<columnas.length;i++)campos.add(campo(id,columnas[i],i+1,"integer","Manual "+columnas[i]));
        var pk=new RestriccionDatos(UUID.randomUUID(),project,id,name+"_pk",RestriccionDatos.Tipo.PK,null,null,
                RestriccionDatos.Resolucion.RESOLVED,List.of(new RestriccionDatos.Miembro(1,campos.getFirst().id(),null)));
        return new EstadoCatalogo(activo(id,name,UUID.randomUUID(),"Descripción manual",3),campos,List.of(pk));
    }
    private EstadoCatalogo conPk(EstadoCatalogo e) {
        var pk=new RestriccionDatos(UUID.randomUUID(),project,e.activo().id(),e.activo().name()+"_pk",RestriccionDatos.Tipo.PK,null,null,
                RestriccionDatos.Resolucion.RESOLVED,List.of(new RestriccionDatos.Miembro(1,e.campos().getFirst().id(),null)));
        return new EstadoCatalogo(e.activo(),e.campos(),List.of(pk));
    }
    private Map<LocalizadorTabla,EstadoCatalogo> mapa(EstadoCatalogo... estados) {
        var m=new java.util.HashMap<LocalizadorTabla,EstadoCatalogo>();
        for(var e:estados)m.put(ReconciliacionCatalogo.localizador(e.activo()),e);
        return m;
    }

    @Test void sinCambiosConservaElEstadoVigenteSinVersionNueva() {
        var v=vigente("clientes","id","nombre");
        var plan=ReconciliacionCatalogo.reconciliar(List.of(conPk(nuevo("clientes","id","nombre"))),mapa(v),ahora,UUID::randomUUID).getFirst();
        assertEquals(Cambio.UNCHANGED,plan.cambio());
        assertSame(v,plan.estado());
    }

    @Test void cambioTecnicoConservaIdsYContenidoManualYCreaVersion() {
        var v=vigente("clientes","id","nombre","baja");
        UUID version=UUID.randomUUID();
        var plan=ReconciliacionCatalogo.reconciliar(List.of(conPk(nuevo("clientes","id","nombre","correo"))),mapa(v),ahora,()->version).getFirst();
        assertEquals(Cambio.CHANGED,plan.cambio());
        assertEquals(v.activo().metadataVersionId(),plan.versionAnterior());
        var a=plan.estado().activo();
        assertEquals(v.activo().id(),a.id()); assertEquals(version,a.metadataVersionId()); assertEquals(4,a.revision());
        assertEquals("Descripción manual",a.businessDescription()); assertEquals(List.of("sinónimo"),a.synonyms());
        var porNombre=new java.util.HashMap<String,CampoDatos>();
        plan.estado().campos().forEach(c->porNombre.put(c.name(),c));
        assertEquals(v.campos().get(1).id(),porNombre.get("nombre").id());
        assertEquals("Manual nombre",porNombre.get("nombre").businessDescription());
        assertEquals(CampoDatos.Estado.MISSING,porNombre.get("baja").status());
        assertEquals(CampoDatos.Estado.ACTIVE,porNombre.get("correo").status());
        assertEquals(v.restricciones().getFirst().id(),plan.estado().restricciones().getFirst().id());
    }

    @Test void fkDelLoteApuntaAlIdYaCatalogado() {
        var padre=vigente("clientes","id");
        var hijo=nuevo("pedidos","id","cliente_id");
        var nuevoPadre=nuevo("clientes","id");
        var fk=new RestriccionDatos(UUID.randomUUID(),project,hijo.activo().id(),"pedidos_cliente_fk",RestriccionDatos.Tipo.FK,
                nuevoPadre.activo().id(),new LocalizadorTabla("ventas","clientes"),RestriccionDatos.Resolucion.RESOLVED,
                List.of(new RestriccionDatos.Miembro(1,hijo.campos().get(1).id(),"id")));
        hijo=new EstadoCatalogo(hijo.activo(),hijo.campos(),List.of(fk));
        var planes=ReconciliacionCatalogo.reconciliar(List.of(hijo,conPk(nuevoPadre)),mapa(padre),ahora,UUID::randomUUID);
        assertEquals(Cambio.CREATED,planes.get(0).cambio());
        assertEquals(padre.activo().id(),planes.get(0).estado().restricciones().getFirst().targetAssetId());
        assertEquals(Cambio.UNCHANGED,planes.get(1).cambio());
    }

    @Test void soloLasTablasActivasDelAlcanceQuedanAusentes() {
        var fuera=new EstadoCatalogo(new ActivoDatos(UUID.randomUUID(),project,source,"otra",ActivoDatos.Tipo.TABLE,"archivo","otra",
                ActivoDatos.Estado.ACTIVE,ActivoDatos.Origen.DECLARED,null,List.of(),UUID.randomUUID(),antes,antes,0),List.of(),List.of());
        var presente=vigente("clientes","id");
        var ausente=vigente("pedidos","id");
        var planes=ReconciliacionCatalogo.ausentes(List.of(fuera,presente,ausente),Set.of("ventas"),
                Set.of(ReconciliacionCatalogo.localizador(presente.activo())),ahora,UUID::randomUUID);
        assertEquals(1,planes.size());
        var a=planes.getFirst().estado().activo();
        assertEquals(ausente.activo().id(),a.id()); assertEquals(ActivoDatos.Estado.MISSING,a.status());
        assertEquals("Descripción manual",a.businessDescription());
        assertEquals(ausente.activo().metadataVersionId(),planes.getFirst().versionAnterior());
    }

    @Test void activoRetiradoNoSeReactiva() {
        var v=vigente("clientes","id");
        var a=v.activo();
        var retirado=new EstadoCatalogo(new ActivoDatos(a.id(),project,source,a.name(),a.kind(),a.originNamespace(),a.originObjectPath(),
                ActivoDatos.Estado.RETIRED,a.structureOrigin(),a.businessDescription(),a.synonyms(),a.metadataVersionId(),antes,antes,a.revision()),
                v.campos(),v.restricciones());
        var plan=ReconciliacionCatalogo.reconciliar(List.of(nuevo("clientes","id","otro")),mapa(retirado),ahora,UUID::randomUUID).getFirst();
        assertEquals(Cambio.UNCHANGED,plan.cambio()); assertSame(retirado,plan.estado());
    }
}

package org.ticfixtures;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.dataanaliticsent.Catalogo.internal.dominio.*;

/** Solo pruebas: crea metadatos/versiones con el repositorio transaccional real de M1.
 * No es una API de producción ni omite autorización en el código publicado. */
public class RecursosPersistidos {
    private final RepositorioCatalogo repo;
    public RecursosPersistidos(RepositorioCatalogo repo){this.repo=repo;}
    public void fuente(UUID project,UUID source,UUID actor){
        var now=Instant.now();
        repo.registrarFuente(new FuenteDatos(source,project,"Fixture "+source,FuenteDatos.Tipo.POSTGRESQL,
            FuenteDatos.Estado.ENABLED,Map.of("host","db.example.test","port","5432","database","empresa"),null,actor,now,now,0));
    }
    public void activo(UUID project,UUID source,UUID asset,UUID actor){
        var now=Instant.now();
        var a=new ActivoDatos(asset,project,source,"Fixture "+asset,ActivoDatos.Tipo.TABLE,"public",asset.toString(),
            ActivoDatos.Estado.ACTIVE,ActivoDatos.Origen.DECLARED,null,List.of(),UUID.randomUUID(),now,now,0);
        var c=new CampoDatos(UUID.randomUUID(),project,asset,"id","id",1,"integer",CampoDatos.TipoLogico.INTEGER,false,null,List.of(),CampoDatos.Estado.ACTIVE);
        repo.registrarActivo(new EstadoCatalogo(a,List.of(c)),actor,UUID.randomUUID());
    }
}

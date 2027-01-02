package org.dataanaliticsent.Catalogo.internal.infraestructura;
import java.util.*;
import org.dataanaliticsent.Catalogo.internal.dominio.*;
import org.dataanaliticsent.TroncoComun.secretos.ProveedorFuentesSecretos;
import org.springframework.stereotype.Component;
@Component
public class ProveedorFuentesSecretosCatalogo implements ProveedorFuentesSecretos {
    private final RepositorioCatalogo repo;
    public ProveedorFuentesSecretosCatalogo(RepositorioCatalogo repo){this.repo=repo;}
    public Optional<Fuente> consultar(UUID project,UUID source){
        return repo.buscarFuente(project,source).filter(f->f.type()==FuenteDatos.Tipo.POSTGRESQL||f.type()==FuenteDatos.Tipo.MYSQL).map(f->new Fuente(f.projectId(),f.id(),
            DestinoFuenteConexion.destino(f),f.status()==FuenteDatos.Estado.ENABLED,f.status()==FuenteDatos.Estado.RETIRED));
    }
}

package org.dataanaliticsent.Catalogo;

import java.io.ByteArrayInputStream;
import java.time.*;
import java.util.*;
import org.dataanaliticsent.Catalogo.internal.aplicacion.*;
import org.dataanaliticsent.Catalogo.internal.dominio.*;
import org.dataanaliticsent.TroncoComun.autorizacion.AutorizacionApi;
import org.dataanaliticsent.TroncoComun.identidad.IdentidadActualApi;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class ServicioJsonTests {
    private void falloCommit(int state) {
        UUID project=UUID.randomUUID(),actor=UUID.randomUUID();var now=Instant.now();
        var identity=mock(IdentidadActualApi.class);when(identity.usuarioId()).thenReturn(actor);
        var storage=mock(AlmacenJson.class);var data=mock(RepositorioJson.class);var publisher=mock(PublicadorJson.class);
        when(storage.guardar(any(),eq(project),eq(actor),eq("/r"),any(),any())).thenAnswer(inv->new ArchivoJson(inv.getArgument(0),project,actor,5,"0".repeat(64),"/r",1,1,true,now));
        var failure=new IllegalStateException("Resultado de commit incierto");doThrow(failure).when(publisher).registrar(any(),eq(actor));
        if(state==0)when(data.archivo(eq(project),any())).thenReturn(Optional.empty());
        if(state==1)when(data.archivo(eq(project),any())).thenAnswer(inv->Optional.of(new ArchivoJson(inv.getArgument(1),project,actor,5,"0".repeat(64),"/r",1,1,true,now)));
        if(state==2)when(data.archivo(eq(project),any())).thenThrow(new IllegalStateException("Base no disponible"));
        var service=new ServicioJson(identity,mock(AutorizacionApi.class),mock(RepositorioFuentes.class),data,storage,publisher,Clock.systemUTC());
        assertSame(failure,assertThrows(IllegalStateException.class,()->service.cargar(project,"/r",new ByteArrayInputStream(new byte[0]))));
        if(state==0)verify(storage).descartar(any());else verify(storage,never()).descartar(any());
    }
    @Test void rollbackConfirmadoPermiteLimpiarSoloElArchivoDeEstaOperacion(){falloCommit(0);}
    @Test void manifiestoPersistidoImpideBorrarAnteCommitIncierto(){falloCommit(1);}
    @Test void baseIndisponibleConservaArchivoHastaConciliar(){falloCommit(2);}
}

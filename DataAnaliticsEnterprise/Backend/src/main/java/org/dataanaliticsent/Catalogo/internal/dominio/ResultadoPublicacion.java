package org.dataanaliticsent.Catalogo.internal.dominio;

import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.dataanaliticsent.Catalogo.DescubrimientoPostgresApi;

/** Resultado de reconciliar un descubrimiento completo con el catálogo vigente. */
public record ResultadoPublicacion(UUID executionId, List<DescubrimientoPostgresApi.TablaRegistrada> tablas,
        List<DescubrimientoPostgresApi.TablaAusente> ausentes) {
    public ResultadoPublicacion {
        Objects.requireNonNull(executionId);
        tablas = List.copyOf(tablas);
        ausentes = List.copyOf(ausentes);
    }
}

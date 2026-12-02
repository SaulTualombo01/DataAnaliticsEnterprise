package org.dataanaliticsent.Gobierno.comun;

import java.util.UUID;

/**
 * Identificador de la operación en curso (request_id) para enlazar eventos, respuestas y registros
 * técnicos. Lo implementa un adaptador sobre CorrelacionOperacionApi del tronco común.
 */
public interface PuertoCorrelacion {
    UUID actual();
}

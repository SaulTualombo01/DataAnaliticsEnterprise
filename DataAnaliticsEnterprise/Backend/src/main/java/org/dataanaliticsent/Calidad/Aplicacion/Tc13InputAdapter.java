package org.dataanaliticsent.Calidad.Aplicacion;

import java.util.*;
import org.dataanaliticsent.Calidad.Dominio.CsvParser;
import org.dataanaliticsent.Calidad.Dominio.QualityEngine;
import org.dataanaliticsent.TroncoComun.lecturas.LecturasApi;

/** raw_cells_v1 -> motor M2. row_number conserva el ordinal TC13, sin sumar encabezados. */
public final class Tc13InputAdapter {
    public QualityEngine.Input adapt(QualityInputCatalog.Profile profile, LecturasApi.Resultado result) {
        if (result == null || result.read() == null) throw invalid();
        var read = result.read();
        if (!profile.project().equals(read.project_id()) || !profile.asset().equals(read.asset_id())
                || !profile.version().equals(read.metadata_version_id()) || !profile.source().equals(read.source_id())
                || !profile.organization().equals(read.organization_id()) || read.read_id() == null
                || read.observed_at() == null || !"raw_cells_v1".equals(read.representation()) || !"live".equals(read.mode())
                || read.scope() == null || read.counts() == null
                || read.field_ids().size() != profile.fields().size() || !Set.copyOf(read.field_ids()).equals(profile.fields().keySet())) throw invalid();
        if (!read.scope().complete() || !"COMPLETED".equals(read.execution_state()))
            throw new QualityProblem(422, "INPUT_PARTIAL", "La lectura TC13 está incompleta. No se calcularon resultados.");
        var counts = read.counts();
        if (read.scope().partial_reason() != null || counts.returned_rows() != result.records().size()
                || counts.returned_rows() > 10000 || counts.serialized_bytes() < 0 || counts.serialized_bytes() > 10485760
                || counts.expected_rows() != null && counts.expected_rows() != counts.returned_rows()) throw invalid();
        var rows = new ArrayList<Map<String, Object>>();
        var numbers = new ArrayList<Long>();
        long expectedRow = 1;
        for (var record : result.records()) {
            if (record.row_number() != expectedRow++ || record.values().size() != profile.fields().size()) throw invalid();
            var row = new LinkedHashMap<String, Object>();
            for (var cell : record.values()) {
                String field = profile.fields().get(cell.field_id());
                if (field == null || cell.state() == null || row.containsKey(field)) throw invalid();
                Object value = switch (cell.state()) {
                    case VALUE -> {
                        if (cell.raw_value() == null || cell.raw_value().length() > 16384) throw invalid();
                        yield CsvParser.typedValue(cell.raw_value(), profile.types().get(field));
                    }
                    case NULL, MISSING -> {
                        if (cell.raw_value() != null) throw invalid();
                        yield null;
                    }
                    case PARSE_ERROR -> throw invalid();
                };
                row.put(field, value);
            }
            rows.add(row); numbers.add(record.row_number());
        }
        return new QualityEngine.Input(rows, Set.copyOf(profile.fields().values()), true, Map.of(), numbers);
    }

    private QualityProblem invalid() {
        return new QualityProblem(422, "INPUT_CONTRACT_INVALID", "El recibo o las celdas TC13 no corresponden al alcance solicitado.");
    }
}

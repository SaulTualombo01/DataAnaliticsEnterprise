package org.dataanaliticsent.Catalogo.internal.infraestructura;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.dataanaliticsent.Catalogo.ConexionFuenteException;
import org.dataanaliticsent.Catalogo.DescubrimientoFallidoException;
import org.dataanaliticsent.Catalogo.DescubrimientoFallidoException.Codigo;
import org.dataanaliticsent.Catalogo.internal.aplicacion.LimitesDescubrimiento;
import org.dataanaliticsent.Catalogo.internal.dominio.*;
import org.dataanaliticsent.Catalogo.internal.dominio.ExtractorPostgres.*;
import org.dataanaliticsent.TroncoComun.secretos.SecretosApi.Uso;
import org.dataanaliticsent.TroncoComun.secretos.SecretosException;
import org.springframework.stereotype.Component;

/** Lee information_schema; MySQL solo expone allí los objetos sobre los que la cuenta tiene algún privilegio. */
@Component
public class ExtractorMetadatosMysql implements ExtractorMysql {
    static final Set<String> SISTEMA = Set.of("mysql", "information_schema", "performance_schema", "sys");
    private final AccesoFuentesProtegido acceso;
    private final LimitesDescubrimiento limites;

    public ExtractorMetadatosMysql(AccesoFuentesProtegido acceso, LimitesDescubrimiento limites) {
        this.acceso = acceso; this.limites = limites;
    }

    @Override
    public List<Tabla> extraer(FuenteDatos fuente) {
        String database = fuente.configuration().get("database");
        if (fuente.type() != FuenteDatos.Tipo.MYSQL || database == null || SISTEMA.contains(database.toLowerCase(Locale.ROOT))) {
            throw new DescubrimientoFallidoException(Codigo.CONFIGURACION_ORIGEN);
        }
        try { return acceso.ejecutar(fuente, Uso.DESCUBRIR_METADATOS, conn -> extraerConConexion(conn, database)); }
        catch (ConexionFuenteException e) { throw new DescubrimientoFallidoException(switch (e.codigo()) {
            case TIMEOUT -> Codigo.LIMITE_EXCEDIDO;
            case AUTHENTICATION_FAILED, ORIGIN_UNAVAILABLE -> Codigo.ORIGEN_NO_DISPONIBLE;
            default -> Codigo.CONFIGURACION_ORIGEN;
        }); }
        catch (SecretosException e) { throw new DescubrimientoFallidoException(Codigo.CONFIGURACION_ORIGEN); }
    }

    private List<Tabla> extraerConConexion(Connection conn, String database) throws SQLException {
        long deadline = System.nanoTime() + limites.getTotalTimeoutSeconds() * 1_000_000_000L;
        conn.setReadOnly(true);
        conn.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);
        conn.setAutoCommit(false);
        try (var q = preparar(conn, "SELECT SCHEMA_NAME FROM information_schema.SCHEMATA WHERE SCHEMA_NAME=?", deadline, 1)) {
            q.setString(1, database);
            try (var rs = q.executeQuery()) {
                if (!rs.next()) throw new DescubrimientoFallidoException(Codigo.ALCANCE_NO_ACCESIBLE);
            }
        }
        List<LocalizadorTabla> tablas = new ArrayList<>();
        try (var q = preparar(conn, """
                SELECT TABLE_SCHEMA,TABLE_NAME FROM information_schema.TABLES
                WHERE TABLE_SCHEMA=? AND TABLE_TYPE='BASE TABLE' ORDER BY TABLE_NAME
                """, deadline, limites.getMaxTables() + 1)) {
            q.setString(1, database);
            try (var rs = q.executeQuery()) {
                while (rs.next()) {
                    tablas.add(new LocalizadorTabla(rs.getString(1), rs.getString(2)));
                    if (tablas.size() > limites.getMaxTables()) throw limite();
                }
            }
        }
        List<Tabla> resultado = new ArrayList<>();
        for (var tabla : tablas) resultado.add(new Tabla(tabla, columnas(conn, tabla, deadline), claves(conn, tabla, deadline)));
        if (System.nanoTime() >= deadline) throw limite();
        conn.commit();
        return List.copyOf(resultado);
    }

    private List<Columna> columnas(Connection conn, LocalizadorTabla tabla, long deadline) throws SQLException {
        List<Columna> resultado = new ArrayList<>();
        try (var q = preparar(conn, """
                SELECT COLUMN_NAME,ORDINAL_POSITION,COLUMN_TYPE,DATA_TYPE,IS_NULLABLE FROM information_schema.COLUMNS
                WHERE TABLE_SCHEMA=? AND TABLE_NAME=? ORDER BY ORDINAL_POSITION
                """, deadline, limites.getMaxColumns() + 1)) {
            q.setString(1, tabla.namespace()); q.setString(2, tabla.name());
            try (var rs = q.executeQuery()) {
                while (rs.next()) {
                    String nativo = rs.getString(3);
                    resultado.add(new Columna(rs.getString(1), rs.getInt(2), nativo, tipo(rs.getString(4), nativo), "YES".equals(rs.getString(5))));
                    if (resultado.size() > limites.getMaxColumns()) throw limite();
                }
            }
        }
        return resultado;
    }

    private List<Clave> claves(Connection conn, LocalizadorTabla tabla, long deadline) throws SQLException {
        var claves = new LinkedHashMap<String, ClaveBuilder>();
        try (var q = preparar(conn, """
                SELECT tc.CONSTRAINT_NAME,tc.CONSTRAINT_TYPE,k.ORDINAL_POSITION,k.COLUMN_NAME,
                    k.REFERENCED_TABLE_SCHEMA,k.REFERENCED_TABLE_NAME,k.REFERENCED_COLUMN_NAME,
                    EXISTS(SELECT 1 FROM information_schema.TABLES t
                        WHERE t.TABLE_SCHEMA=k.REFERENCED_TABLE_SCHEMA AND t.TABLE_NAME=k.REFERENCED_TABLE_NAME) AS target_accessible
                FROM information_schema.TABLE_CONSTRAINTS tc
                JOIN information_schema.KEY_COLUMN_USAGE k ON k.CONSTRAINT_SCHEMA=tc.CONSTRAINT_SCHEMA
                    AND k.TABLE_NAME=tc.TABLE_NAME AND k.CONSTRAINT_NAME=tc.CONSTRAINT_NAME
                WHERE tc.TABLE_SCHEMA=? AND tc.TABLE_NAME=? AND tc.CONSTRAINT_TYPE IN ('PRIMARY KEY','UNIQUE','FOREIGN KEY')
                ORDER BY tc.CONSTRAINT_TYPE,tc.CONSTRAINT_NAME,k.ORDINAL_POSITION
                """, deadline, limites.getMaxKeyMembers() + 1)) {
            q.setString(1, tabla.namespace()); q.setString(2, tabla.name());
            int miembros = 0;
            try (var rs = q.executeQuery()) {
                while (rs.next()) {
                    if (++miembros > limites.getMaxKeyMembers()) throw limite();
                    RestriccionDatos.Tipo tipo = switch (rs.getString(2)) {
                        case "PRIMARY KEY" -> RestriccionDatos.Tipo.PK;
                        case "UNIQUE" -> RestriccionDatos.Tipo.UNIQUE;
                        case "FOREIGN KEY" -> RestriccionDatos.Tipo.FK;
                        default -> throw new IllegalStateException("Tipo de clave no soportado");
                    };
                    boolean fk = tipo == RestriccionDatos.Tipo.FK, accesible = !fk || rs.getBoolean(8);
                    String nombre = rs.getString(1);
                    LocalizadorTabla destino = fk ? new LocalizadorTabla(rs.getString(5), rs.getString(6)) : null;
                    var builder = claves.computeIfAbsent(tipo + "\u0000" + nombre, k -> new ClaveBuilder(nombre, tipo, destino, accesible));
                    builder.members.add(new MiembroClave(rs.getInt(3), rs.getString(4), fk && accesible ? rs.getString(7) : null));
                }
            }
        }
        return claves.values().stream().map(c -> new Clave(c.name, c.kind, c.target, c.accessible, c.members)).toList();
    }

    private PreparedStatement preparar(Connection conn, String sql, long deadline, int maxRows) throws SQLException {
        long remaining = deadline - System.nanoTime();
        if (remaining <= 0) throw limite();
        PreparedStatement query = conn.prepareStatement(sql);
        try {
            query.setQueryTimeout((int) Math.min(limites.getQueryTimeoutSeconds(), (remaining + 999_999_999L) / 1_000_000_000L));
            query.setMaxRows(maxRows);
            return query;
        } catch (SQLException error) { query.close(); throw error; }
    }

    static CampoDatos.TipoLogico tipo(String dataType, String columnType) {
        String t = dataType == null ? "" : dataType.toLowerCase(Locale.ROOT);
        String c = columnType == null ? "" : columnType.toLowerCase(Locale.ROOT);
        if (c.startsWith("tinyint(1)") || c.equals("bit(1)") || t.equals("boolean")) return CampoDatos.TipoLogico.BOOLEAN;
        return switch (t) {
            case "tinyint", "smallint", "mediumint", "int", "integer", "bigint", "year" -> CampoDatos.TipoLogico.INTEGER;
            case "decimal", "numeric", "float", "double", "real" -> CampoDatos.TipoLogico.NUMBER;
            case "date" -> CampoDatos.TipoLogico.DATE;
            case "datetime", "timestamp" -> CampoDatos.TipoLogico.DATETIME;
            case "char", "varchar", "tinytext", "text", "mediumtext", "longtext", "enum", "set" -> CampoDatos.TipoLogico.STRING;
            default -> CampoDatos.TipoLogico.UNKNOWN;
        };
    }

    private static DescubrimientoFallidoException limite() { return new DescubrimientoFallidoException(Codigo.LIMITE_EXCEDIDO); }

    private static final class ClaveBuilder {
        final String name; final RestriccionDatos.Tipo kind; final LocalizadorTabla target; final boolean accessible;
        final List<MiembroClave> members = new ArrayList<>();
        ClaveBuilder(String name, RestriccionDatos.Tipo kind, LocalizadorTabla target, boolean accessible) {
            this.name = name; this.kind = kind; this.target = target; this.accessible = accessible;
        }
    }
}

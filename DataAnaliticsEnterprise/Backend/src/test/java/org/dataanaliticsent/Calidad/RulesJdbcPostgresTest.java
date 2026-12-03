package org.dataanaliticsent.Calidad;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ConcurrentModificationException;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.dataanaliticsent.Calidad.Aplicacion.RuleRepository;
import org.dataanaliticsent.Calidad.Dominio.QualityEngine;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

import static org.junit.jupiter.api.Assertions.*;

@Tag("postgres")
@SpringBootTest
class RulesJdbcPostgresTest {
    private static final Instant CREATED = Instant.parse("2026-12-01T15:00:00Z");
    @Autowired RuleRepository repository;
    @Autowired JdbcClient jdbc;
    @Autowired Flyway flyway;

    @Test
    void migraV60YRecuperaLaDefinicionSinPerderVersionNiDecimales() {
        Fixture fixture = fixture();
        var definition = definition();
        var rule = repository.create(fixture.project(), fixture.asset(), "Correo obligatorio",
                definition, fixture.actor(), CREATED);
        assertEquals(rule, repository.find(fixture.project(), rule.id()).orElseThrow());
        var versions = repository.versions(fixture.project(), rule.id(), 0, 25);
        assertEquals(1, versions.size());
        assertEquals(definition, versions.getFirst().definition());
        assertEquals(rule.currentVersionId(), versions.getFirst().id());
        assertEquals(0, flyway.migrate().migrationsExecuted);
        assertEquals(1L, jdbc.sql("SELECT count(*) FROM flyway_schema_history WHERE version='60' AND success")
                .query(Long.class).single());
    }

    @Test
    void lecturaYEscrituraAjenasNoAlcanzanUnaRegla() {
        Fixture owner = fixture();
        Fixture other = fixture();
        var rule = repository.create(owner.project(), owner.asset(), "Regla", definition(), owner.actor(), CREATED);
        assertTrue(repository.find(other.project(), rule.id()).isEmpty());
        assertTrue(repository.list(other.project(), owner.asset(), 0, 25).isEmpty());
        assertTrue(repository.versions(other.project(), rule.id(), 0, 25).isEmpty());
        assertThrows(ConcurrentModificationException.class, () -> repository.update(other.project(),
                rule.id(), 0, "Nombre ajeno", false));
        assertThrows(ConcurrentModificationException.class, () -> repository.appendVersion(other.project(),
                rule.id(), 0, definition(), other.actor(), CREATED));
        assertEquals(rule, repository.find(owner.project(), rule.id()).orElseThrow());
    }

    @Test
    void desactivarYRenombrarConservaVersionYRechazaRevisionObsoleta() {
        Fixture fixture = fixture();
        var rule = repository.create(fixture.project(), fixture.asset(), "Original", definition(), fixture.actor(), CREATED);
        var changed = repository.update(fixture.project(), rule.id(), 0, "Revisada", false);
        assertEquals(1, changed.revision());
        assertFalse(changed.enabled());
        assertEquals(rule.currentVersionId(), changed.currentVersionId());
        assertEquals(1, repository.versions(fixture.project(), rule.id(), 0, 25).size());
        assertThrows(ConcurrentModificationException.class,
                () -> repository.update(fixture.project(), rule.id(), 0, "Obsoleta", true));
        assertEquals(changed, repository.find(fixture.project(), rule.id()).orElseThrow());
    }

    @Test
    void nuevaVersionActualizaLaRevisionYElHistorialEsInmutable() {
        Fixture fixture = fixture();
        var original = definition();
        var rule = repository.create(fixture.project(), fixture.asset(), "Original", original, fixture.actor(), CREATED);
        var second = repository.appendVersion(fixture.project(), rule.id(), 0, definition(), fixture.actor(), CREATED);
        var changed = repository.find(fixture.project(), rule.id()).orElseThrow();
        assertEquals(2, second.number());
        assertEquals(1, changed.revision());
        assertEquals(second.id(), changed.currentVersionId());
        assertEquals(original, repository.versions(fixture.project(), rule.id(), 0, 25).getLast().definition());
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.sql("""
                UPDATE m2.rule_versions SET definition='{}' WHERE project_id=:project AND id=:id
                """).param("project", fixture.project()).param("id", original.versionId()).update());
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.sql("""
                DELETE FROM m2.rule_versions WHERE project_id=:project AND id=:id
                """).param("project", fixture.project()).param("id", original.versionId()).update());
    }

    @Test
    void falloDeVersionDuplicadaRevierteLaCreacionCompleta() {
        Fixture fixture = fixture();
        var definition = definition();
        repository.create(fixture.project(), fixture.asset(), "Original", definition, fixture.actor(), CREATED);
        assertThrows(DataIntegrityViolationException.class, () -> repository.create(fixture.project(),
                fixture.asset(), "Debe revertirse", definition, fixture.actor(), CREATED));
        assertEquals(1, repository.list(fixture.project(), fixture.asset(), 0, 25).size());
    }

    @Test
    void referenciasCompuestasImpidenCruzarReglasYProyectos() {
        Fixture owner = fixture();
        Fixture other = fixture();
        var rule = repository.create(owner.project(), owner.asset(), "Original", definition(), owner.actor(), CREATED);
        var foreign = repository.create(other.project(), other.asset(), "Otra", definition(), other.actor(), CREATED);
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.sql("""
                UPDATE m2.quality_rules SET current_version_id=:version WHERE project_id=:project AND id=:id
                """).param("version", foreign.currentVersionId()).param("project", owner.project()).param("id", rule.id()).update());
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.sql("""
                UPDATE m2.quality_rules SET asset_id=:asset WHERE project_id=:project AND id=:id
                """).param("asset", other.asset()).param("project", owner.project()).param("id", rule.id()).update());
    }

    @Test
    void dosCambiosConcurrentesConLaMismaRevisionTienenUnSoloGanador() throws Exception {
        Fixture fixture = fixture();
        var rule = repository.create(fixture.project(), fixture.asset(), "Original", definition(), fixture.actor(), CREATED);
        var start = new CountDownLatch(1);
        Callable<Boolean> change = () -> {
            assertTrue(start.await(5, TimeUnit.SECONDS));
            try {
                repository.appendVersion(fixture.project(), rule.id(), 0, definition(), fixture.actor(), CREATED);
                return true;
            } catch (ConcurrentModificationException conflict) {
                return false;
            }
        };
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(change);
            var second = executor.submit(change);
            start.countDown();
            assertNotEquals(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS));
        }
        assertEquals(1, repository.find(fixture.project(), rule.id()).orElseThrow().revision());
        assertEquals(2, repository.versions(fixture.project(), rule.id(), 0, 25).size());
    }

    @Test
    void paginacionAcotadaFiltraElActivoAntesDeLimitar() {
        Fixture fixture = fixture();
        var first = repository.create(fixture.project(), fixture.asset(), "Primera", definition(), fixture.actor(), CREATED);
        var second = repository.create(fixture.project(), fixture.asset(), "Segunda", definition(), fixture.actor(), CREATED.plusSeconds(1));
        repository.create(fixture.project(), UUID.randomUUID(), "Otro activo", definition(), fixture.actor(), CREATED.plusSeconds(2));
        assertEquals(List.of(second), repository.list(fixture.project(), fixture.asset(), 0, 1));
        assertEquals(List.of(first), repository.list(fixture.project(), fixture.asset(), 1, 1));
        assertThrows(IllegalArgumentException.class, () -> repository.list(fixture.project(), fixture.asset(), -1, 25));
        assertThrows(IllegalArgumentException.class, () -> repository.versions(fixture.project(), first.id(), 0, 101));
    }

    private QualityEngine.Rule definition() {
        return new QualityEngine.Rule(UUID.randomUUID(), QualityEngine.Dimension.COMPLETENESS,
                QualityEngine.Kind.REQUIRED, List.of("correo"), new BigDecimal("98.75"),
                new BigDecimal("100"), false, true, null, null, Set.of(),
                null, null, null, null, null, null);
    }

    private Fixture fixture() {
        UUID actor = UUID.randomUUID(), organization = UUID.randomUUID(), project = UUID.randomUUID();
        jdbc.sql("INSERT INTO identidad.usuario(id,email,display_name) VALUES(:id,:email,'Prueba M2')")
                .param("id", actor).param("email", actor + "@example.test").update();
        jdbc.sql("INSERT INTO contexto.organizacion(id,name) VALUES(:id,'Prueba M2')").param("id", organization).update();
        jdbc.sql("INSERT INTO contexto.proyecto(id,organization_id,name) VALUES(:id,:organization,'Prueba M2')")
                .param("id", project).param("organization", organization).update();
        return new Fixture(actor, project, UUID.randomUUID());
    }

    private record Fixture(UUID actor, UUID project, UUID asset) { }
}

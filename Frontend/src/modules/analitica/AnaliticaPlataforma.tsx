'use client';

import { useCallback, useRef, useState } from 'react';
import { z } from 'zod';
import { Button } from '@/components/ui/button';
import { Card, CardContent, CardDescription, CardFooter, CardHeader, CardTitle } from '@/components/ui/card';
import { Field, FieldLabel } from '@/components/ui/field';
import { Input } from '@/components/ui/input';
import { Skeleton } from '@/components/ui/skeleton';
import { Tabs, TabsContent, TabsList, TabsTrigger } from '@/components/ui/tabs';
import { useToastManager } from '@/components/ui/toast';
import { ApiError, UUID } from '@/shared/errors';
import { Empty } from '@/platform/ui';
import { createAnaliticaApi, AnaliticaApi, KpiEvaluateRequest, KpiCode, ESTADO_LABEL, MOTIVO_LABEL, KPIS_NO_IMPLEMENTADOS, KPI_TICKET_PROMEDIO } from './api/analiticaApi';

const uuidSchema = z.string().trim().toLowerCase().refine(v => UUID.test(v), 'Identificador de activo inválido (UUID requerido)');

const KPI_LABEL: Record<KpiCode, string> = {
  TICKET_PROMEDIO: 'Ticket Promedio',
  DQ_VALIDEZ: 'Validez de datos (no implementado)',
  DQ_UNICIDAD: 'Unicidad de datos (no implementado)',
  VOL_FILAS: 'Volumen de filas (no implementado)',
  VOL_VARIACION: 'Variación de volumen (no implementado)',
  COMP_COLUMNA: 'Completitud de columna (no implementado)',
  COMP_ACTIVO: 'Completitud de activo (no implementado)',
  PERF_LATENCIA_LECTURA: 'Latencia de lectura (no implementado)',
  PERF_THROUGHPUT: 'Throughput de lectura (no implementado)',
};

type ResultadoEvaluado = Awaited<ReturnType<AnaliticaApi['evaluarKpis']>>;

function moneda(value: number | null) {
  return value == null ? '—' : new Intl.NumberFormat('es-EC', { style: 'currency', currency: 'USD', minimumFractionDigits: 2 }).format(value);
}

function porcentaje(value: number | null) {
  return value == null ? '—' : new Intl.NumberFormat('es-EC', { style: 'percent', minimumFractionDigits: 1, maximumFractionDigits: 1 }).format(value);
}

function fechaHora(iso: string | null) {
  return iso == null ? '—' : new Date(iso).toLocaleString('es-EC', { dateStyle: 'medium', timeStyle: 'short' });
}

function kpiLabel(estado: 'completed' | 'partial' | 'empty' | undefined) {
  return estado == null ? '—' : ESTADO_LABEL[estado as 'completed' | 'partial' | 'empty'];
}

function motivoLabel(reason: string | null | undefined) {
  return reason == null ? '—' : (MOTIVO_LABEL as Record<string, string>)[reason] ?? reason;
}

function KpiTarjeta({ kpi }: { kpi: { code: KpiCode; value: number | null; status: string; reason: string | null } }) {
  const estadoOk = kpi.status === 'ok';
  return (
    <Card className="flex flex-col gap-3">
      <CardHeader className="flex flex-row items-center justify-between gap-2 p-3">
        <CardTitle className="text-sm font-medium">{KPI_LABEL[kpi.code]}</CardTitle>
        <span className={`text-xs font-semibold rounded-full px-2 py-1 ${estadoOk ? 'bg-green-100 text-green-800' : 'bg-amber-100 text-amber-800'}`}>
          {kpi.status === 'ok' ? 'OK' : 'No evaluable'}
        </span>
      </CardHeader>
      <CardContent className="p-3">
        <div className="text-2xl font-semibold">{moneda(kpi.value)}</div>
        {kpi.reason && <CardDescription className="text-sm text-muted-foreground">{kpi.reason}</CardDescription>}
      </CardContent>
    </Card>
  );
}

export function AnaliticaPlataforma({ proyecto, permisos }: { proyecto: { project_id: string; project_name: string } | null; permisos: string[] }) {
  const [assetId, setAssetId] = useState('');
  const [assetInvalido, setAssetInvalido] = useState(false);
  const [kpiCodes, setKpiCodes] = useState<KpiCode[]>([KPI_TICKET_PROMEDIO]);
  const [from, setFrom] = useState<string>('');
  const [to, setTo] = useState<string>('');
  const [windowInvalido, setWindowInvalido] = useState(false);

  const [cargando, setCargando] = useState(false);
  const [resultado, setResultado] = useState<ResultadoEvaluado | null>(null);
  const [error, setError] = useState<string | null>(null);

  const toasts = useToastManager();
  const apiRef = useRef<AnaliticaApi | null>(null);
  if (!apiRef.current) apiRef.current = createAnaliticaApi();

  const puedeEvaluar = permisos.includes('m4.kpis.evaluate');

  const evaluar = useCallback(async () => {
    setAssetInvalido(false);
    setWindowInvalido(false);
    setError(null);
    setResultado(null);

    try {
      uuidSchema.parse(assetId);
    } catch {
      setAssetInvalido(true);
      return;
    }

    const solicitud: KpiEvaluateRequest = { asset_id: assetId, kpi_codes: kpiCodes };
    if (from && to) {
      if (new Date(from) >= new Date(to)) {
        setWindowInvalido(true);
        return;
      }
      solicitud.window = { from, to };
    }

    setCargando(true);
    try {
      const datos = await apiRef.current!.evaluarKpis(proyecto!.project_id, solicitud);
      setResultado(datos);
    } catch (e) {
      let mensaje = 'No se pudo completar la evaluación.';
      if (e instanceof ApiError) {
        if (e.status === 403) mensaje = 'No tienes permiso para evaluar KPIs en este proyecto.';
        else if (e.status === 404) mensaje = 'El activo no existe o no pertenece a este proyecto.';
        else if (e.status === 503) mensaje = 'La analítica no está disponible en este momento.';
        else if (e.message) mensaje = e.message;
      }
      setError(mensaje);
      toasts.add({ type: 'error', title: 'Error de evaluación', description: mensaje });
    } finally {
      setCargando(false);
    }
  }, [assetId, kpiCodes, from, to, proyecto, toasts]);

  const activeKpis = kpiCodes.filter((c): c is Exclude<KpiCode, typeof KPI_TICKET_PROMEDIO> => c !== KPI_TICKET_PROMEDIO);
  const scope = resultado?.scope;

  return (
    <section className="m4-plataforma space-y-4">
      <Card>
        <CardHeader>
          <CardTitle className="text-lg font-semibold">Evaluación de KPIs — M4 Analítica</CardTitle>
          <CardDescription>
            Ejecuta TICKET_PROMEDIO sobre un activo autorizado del proyecto{' '}
            <strong>{proyecto?.project_name}</strong>. Los resultados provienen de una lectura real TC13 con recibo.
          </CardDescription>
        </CardHeader>
        <CardContent className="space-y-4">
          {!puedeEvaluar ? (
            <div className="p-4 rounded-xl bg-amber-50 border border-amber-200 text-amber-900 text-sm">
              No tienes el permiso <code>m4.kpis.evaluate</code> en este proyecto. Solicítalo al administrador.
            </div>
          ) : (
            <>
              <div className="grid grid-cols-1 gap-4 sm:grid-cols-2 lg:grid-cols-3">
                <Field>
                  <FieldLabel>Identificador del activo</FieldLabel>
                  <Input
                    value={assetId}
                    onChange={(e) => setAssetId(e.target.value)}
                    placeholder="UUID del activo (p. ej. f5671a70-...)"
                    aria-invalid={assetInvalido}
                  />
                  {assetInvalido && <p role="alert" className="text-sm text-danger">Escribe un UUID completo en minúsculas.</p>}
                </Field>
                <Field>
                  <FieldLabel>KPIs a evaluar</FieldLabel>
                  <div className="space-y-2">
                    <label className="flex items-center gap-2 cursor-pointer select-none">
                      <input
                        type="checkbox"
                        checked={kpiCodes.includes(KPI_TICKET_PROMEDIO)}
                        onChange={() => setKpiCodes([KPI_TICKET_PROMEDIO])}
                        disabled
                        aria-label="Ticket Promedio (siempre incluido)"
                      />
                      <span className="text-sm font-medium">Ticket Promedio</span>
                      <span className="text-xs text-muted-foreground">(implementado)</span>
                    </label>
                    {KPIS_NO_IMPLEMENTADOS.map((c) => (
                      <label key={c} className="flex items-center gap-2 cursor-pointer select-none opacity-60">
                        <input type="checkbox" checked={false} disabled readOnly />
                        <span className="text-sm">{KPI_LABEL[c]}</span>
                      </label>
                    ))}
                  </div>
                </Field>
                <Field className="flex flex-col gap-2">
                  <FieldLabel>Ventana opcional [from, to)</FieldLabel>
                  <div className="flex gap-2">
                    <Input type="datetime-local" value={from} onChange={(e) => setFrom(e.target.value)} placeholder="Desde" />
                    <Input type="datetime-local" value={to} onChange={(e) => setTo(e.target.value)} placeholder="Hasta" />
                  </div>
                  {windowInvalido && <p role="alert" className="text-sm text-danger">La fecha desde debe ser anterior a la hasta.</p>}
                </Field>
              </div>
              <Button onClick={evaluar} disabled={cargando || !assetId || !puedeEvaluar}>
                {cargando ? 'Evaluando…' : 'Evaluar KPIs'}
              </Button>
            </>
          )}
        </CardContent>
      </Card>

      {cargando && resultado == null && error == null ? (
        <section className="notice" role="status" aria-label="Cargando KPI">
          <Skeleton className="h-8 w-32" /><Skeleton className="h-8 w-48 mt-2" />
          <p className="text-sm text-muted-foreground mt-2">Cargando resultados de la lectura TC13…</p>
        </section>
      ) : null}

      {error && resultado == null ? (
        <div className="p-4 rounded-xl bg-destructive/10 border border-destructive/20 text-destructive text-sm" role="alert">
          {error}
        </div>
      ) : null}

      {resultado ? (
        <Card>
          <CardHeader>
            <CardTitle>Resultado de la evaluación</CardTitle>
          </CardHeader>
          <CardContent className="space-y-4">
            <div className="grid grid-cols-1 sm:grid-cols-2 lg:grid-cols-4 gap-3">
              <div className="flex flex-col gap-1">
                <span className="text-xs text-muted-foreground">Estado</span>
                <span className="font-semibold">{kpiLabel(resultado.execution_state)}</span>
              </div>
              <div className="flex flex-col gap-1">
                <span className="text-xs text-muted-foreground">Recibo TC13</span>
                <span className="text-sm font-mono">{resultado.read_id ?? '—'}</span>
              </div>
              <div className="flex flex-col gap-1">
                <span className="text-xs text-muted-foreground">Fuente</span>
                <span className="text-sm font-mono">{resultado.source_id ?? '—'}</span>
              </div>
              <div className="flex flex-col gap-1">
                <span className="text-xs text-muted-foreground">Versión de metadatos</span>
                <span className="text-sm font-mono">{resultado.metadata_version_id ?? '—'}</span>
              </div>
            </div>

            <div className="flex flex-col gap-1">
              <span className="text-xs text-muted-foreground">Cobertura</span>
              <span className="font-semibold">{porcentaje(scope?.coverage_ratio ?? null)}</span>
              <span className="text-xs text-muted-foreground">
                {scope?.rows_evaluated ?? 0} filas evaluadas · {scope?.rows_excluded ?? 0} excluidas
              </span>
            </div>

            <Tabs defaultValue="resultados">
              <TabsList>
                <TabsTrigger value="resultados">KPIs</TabsTrigger>
                <TabsTrigger value="detalle">Detalle del recibo</TabsTrigger>
              </TabsList>
              <TabsContent value="resultados" className="space-y-2">
                {resultado.results.map((r) => (
                  <KpiTarjeta key={r.kpi_code} kpi={{ code: r.kpi_code, value: r.value, status: r.status, reason: r.not_evaluable_reason ? motivoLabel(r.not_evaluable_reason) : null }} />
                ))}
                {activeKpis.length > 0 && (
                  <div className="p-3 rounded-lg bg-muted/50 text-sm text-muted-foreground">
                    Los KPIs seleccionados ({activeKpis.join(', ')}) aún no están implementados y se muestran como no evaluables.
                  </div>
                )}
              </TabsContent>
              <TabsContent value="detalle" className="space-y-2">
                <div className="flex flex-col gap-1">
                  <span className="text-xs text-muted-foreground">Evaluado en</span>
                  <span className="text-sm">{fechaHora(resultado.evaluated_at)}</span>
                </div>
                <div className="flex flex-col gap-1">
                  <span className="text-xs text-muted-foreground">Activo</span>
                  <span className="text-sm font-mono">{resultado.asset_id}</span>
                </div>
                <div className="flex flex-col gap-1">
                  <span className="text-xs text-muted-foreground">Proyecto</span>
                  <span className="text-sm">{proyecto?.project_name}</span>
                </div>
                <div className="flex flex-col gap-1">
                  <span className="text-xs text-muted-foreground">Ventana aplicada</span>
                  <span className="text-sm">{from || to ? `${from} → ${to}` : 'Sin ventana'}</span>
                </div>
              </TabsContent>
            </Tabs>
          </CardContent>
          <CardFooter className="p-3">
            <Button variant="outline" size="sm" onClick={() => { setResultado(null); setError(null); }}>
              Nueva evaluación
            </Button>
          </CardFooter>
        </Card>
      ) : (
        <Empty title="Selecciona un activo y evalúa">
          <p>Elige un proyecto de trabajo, identifica un activo autorizado y pulsa Evaluar KPIs.</p>
        </Empty>
      )}
    </section>
  );
}

export type { ExecutionState, NotEvaluableReason } from './api/analiticaApi';

import { useEffect, useState } from 'react'
import { ArrowDown, ArrowUp, Minus, TriangleAlert } from 'lucide-react'
import { Area, CartesianGrid, ComposedChart, Line, ReferenceDot, ResponsiveContainer, Tooltip, XAxis, YAxis } from 'recharts'

import KpiBuilderForm from '@/components/KpiBuilderForm'
import { Badge, type BadgeTone } from '@/components/ui/badge'
import { Button } from '@/components/ui/button'
import { Card, CardAction, CardContent, CardDescription, CardHeader, CardTitle } from '@/components/ui/card'
import { Skeleton } from '@/components/ui/skeleton'
import { Tabs, TabsContent, TabsList, TabsTrigger } from '@/components/ui/tabs'
import { toast } from '@/components/ui/toast'
import summaryMock from '@/mocks/ticket-promedio.summary.json'
import { Numero } from '@/shared/movimiento'

type LatestKpi = {
  kpi_code: string
  value: number | null
  unit: string
  status: string
  scope_complete: boolean
  evaluated_at: string
}

type DashboardSummary = {
  project_id: string
  generated_at: string
  execution_state: string
  dashboards: { id: string; name: string; widget_count: number }[]
  latest_kpis: LatestKpi[]
}

const SIMULATED_DELAY_MS = 2000
const KPI_CODE = 'TICKET_PROMEDIO'

// Mismos valores que KpiStatus en docs/contratos/m4/analitica-http.schema.json.
const STATUS: Record<string, { label: string; tone: BadgeTone }> = {
  ok: { label: 'Dentro del umbral', tone: 'success' },
  warning: { label: 'Advertencia', tone: 'warning' },
  critical: { label: 'Crítico', tone: 'danger' },
  not_evaluable: { label: 'No evaluable', tone: 'neutral' },
}

const dayFormatter = new Intl.DateTimeFormat('es', { day: '2-digit', month: 'short', timeZone: 'UTC' })
const longDayFormatter = new Intl.DateTimeFormat('es', { weekday: 'long', day: 'numeric', month: 'long', timeZone: 'UTC' })
const valueFormatter = new Intl.NumberFormat('es-EC', { minimumFractionDigits: 2, maximumFractionDigits: 2 })

type Reading = { day: string; longDay: string; value: number; unit: string; status: string }

function toReadings(summary: DashboardSummary): Reading[] {
  return summary.latest_kpis.flatMap((kpi) => {
    if (kpi.kpi_code !== KPI_CODE || kpi.value === null) return []
    const evaluatedAt = new Date(kpi.evaluated_at)
    return [{
      day: dayFormatter.format(evaluatedAt),
      longDay: longDayFormatter.format(evaluatedAt),
      value: kpi.value,
      unit: kpi.unit,
      status: kpi.status,
    }]
  })
}

function Dashboard() {
  const [summary, setSummary] = useState<DashboardSummary | null>(null)

  useEffect(() => {
    const timer = setTimeout(() => setSummary(summaryMock.data), SIMULATED_DELAY_MS)
    return () => clearTimeout(timer)
  }, [])

  const readings = summary === null ? null : toReadings(summary)

  return (
    <Tabs defaultValue="resumen">
      <TabsList>
        <TabsTrigger value="resumen">Resumen</TabsTrigger>
        <TabsTrigger value="nuevo-kpi">Nuevo KPI</TabsTrigger>
      </TabsList>

      <TabsContent value="resumen" className="grid gap-5 xl:grid-cols-[minmax(0,1.9fr)_minmax(18rem,1fr)]">
        <TrendCard readings={readings} />
        <ReadingsCard readings={readings} />
      </TabsContent>

      <TabsContent value="nuevo-kpi">
        <Card>
          <div className="grid gap-6 lg:grid-cols-[minmax(0,1fr)_minmax(0,2.2fr)] lg:gap-4">
            <CardHeader>
              <CardTitle role="heading" aria-level={2}>Nuevo KPI</CardTitle>
              <CardDescription>Define un indicador y su umbral de alerta.</CardDescription>
            </CardHeader>
            <CardContent>
              <KpiBuilderForm />
            </CardContent>
          </div>
        </Card>
      </TabsContent>
    </Tabs>
  )
}

function TrendCard({ readings }: { readings: Reading[] | null }) {
  const latest = readings?.at(-1)
  return (
    <Card className="ink-card">
      <CardHeader>
        <CardTitle role="heading" aria-level={2}>Ticket Promedio</CardTitle>
        <CardDescription>Datos sintéticos · últimos 7 días</CardDescription>
        {latest ? <CardAction><StatusBadge status={latest.status} /></CardAction> : null}
      </CardHeader>
      <CardContent className="flex flex-1 flex-col gap-6">
        {readings === null ? (
          <div className="flex flex-col gap-6" aria-busy="true" aria-label="Cargando KPI">
            <Skeleton className="h-12 w-52" />
            <Skeleton className="h-72 w-full rounded-xl" />
          </div>
        ) : latest ? (
          <>
            <LatestValue latest={latest} previous={readings.at(-2)} />
            <TrendChart readings={readings} latest={latest} />
          </>
        ) : (
          <p className="py-12 text-center text-muted-foreground">Todavía no hay evaluaciones de este indicador.</p>
        )}
      </CardContent>
    </Card>
  )
}

function StatusBadge({ status }: { status: string }) {
  const { label, tone } = STATUS[status] ?? STATUS.not_evaluable
  return <Badge tone={tone}>{label}</Badge>
}

const formatValue = (value: number) => valueFormatter.format(value)

function LatestValue({ latest, previous }: { latest: Reading; previous?: Reading }) {
  const change = previous ? latest.value - previous.value : 0
  const ChangeIcon = change > 0 ? ArrowUp : change < 0 ? ArrowDown : Minus
  return (
    <div className="flex flex-wrap items-end gap-x-4 gap-y-2">
      <p className="text-5xl leading-none font-semibold tracking-[-0.035em] text-brand">
        <Numero valor={latest.value} formato={formatValue} />
        <span className="ml-2 text-xl font-medium tracking-normal text-muted-foreground">{latest.unit}</span>
      </p>
      {previous ? (
        <p className="flex items-center gap-1.5 pb-0.5 text-sm text-muted-foreground">
          <ChangeIcon className="size-4 text-primary" aria-hidden="true" />
          <span className="font-semibold text-foreground">
            {change > 0 ? '+' : ''}{valueFormatter.format(change)} {latest.unit}
          </span>
          frente al {previous.day}
        </p>
      ) : null}
    </div>
  )
}

function TrendChart({ readings, latest }: { readings: Reading[]; latest: Reading }) {
  return (
    <div className="h-72 w-full">
      <ResponsiveContainer width="100%" height="100%">
        <ComposedChart data={readings} margin={{ top: 12, right: 20, bottom: 0, left: 0 }}>
          <defs>
            <linearGradient id="m4-trend-fill" x1="0" y1="0" x2="0" y2="1">
              <stop offset="0%" stopColor="var(--primary)" stopOpacity={0.2} />
              <stop offset="100%" stopColor="var(--primary)" stopOpacity={0} />
            </linearGradient>
          </defs>
          <CartesianGrid stroke="var(--border)" vertical={false} />
          <XAxis dataKey="day" tick={{ fill: 'var(--muted-foreground)' }} fontSize={12} tickLine={false} axisLine={false} tickMargin={10} height={34} interval="preserveEnd" />
          <YAxis domain={['auto', 'auto']} tick={{ fill: 'var(--muted-foreground)' }} fontSize={12} tickLine={false} axisLine={false} tickMargin={8} width={40} />
          <Tooltip
            cursor={{ stroke: 'var(--input)', strokeWidth: 1 }}
            contentStyle={{ background: 'var(--popover)', border: 0, borderRadius: 'var(--radius)', boxShadow: 'var(--shadow-float)', fontSize: 13, padding: '10px 14px' }}
            labelStyle={{ color: 'var(--muted-foreground)' }}
            itemStyle={{ color: 'var(--foreground)', fontWeight: 600, padding: 0 }}
            separator=""
            formatter={(value) => [`${valueFormatter.format(Number(value))} ${latest.unit}`, '']}
          />
          <Area type="monotone" dataKey="value" stroke="none" fill="url(#m4-trend-fill)" tooltipType="none" activeDot={false} />
          <Line animationDuration={1200} animationEasing="ease-in-out" type="monotone" dataKey="value" stroke="var(--primary)" strokeWidth={2.5} strokeLinecap="round" dot={false} activeDot={{ r: 5, stroke: 'var(--card)', strokeWidth: 2 }} />
          <ReferenceDot x={latest.day} y={latest.value} r={5} fill="var(--primary)" stroke="var(--card)" strokeWidth={2} />
        </ComposedChart>
      </ResponsiveContainer>
    </div>
  )
}

function ReadingsCard({ readings }: { readings: Reading[] | null }) {
  const showQualityWarning = () =>
    toast.add({
      type: 'warning',
      title: 'Advertencia de calidad',
      description: 'Advertencia: Exactitud del dato al 94%',
    })
  const values = readings?.map((reading) => reading.value) ?? []
  const highest = Math.max(...values)
  const lowest = Math.min(...values)

  return (
    <Card>
      <CardHeader>
        <CardTitle role="heading" aria-level={2}>Evaluaciones</CardTitle>
        <CardDescription>De la más reciente a la más antigua.</CardDescription>
      </CardHeader>
      <CardContent className="flex flex-1 flex-col justify-between gap-5">
        {readings === null ? (
          <div className="flex flex-col gap-4" aria-hidden="true">
            {Array.from({ length: 7 }, (_, row) => <Skeleton key={row} className="h-7 w-full" />)}
          </div>
        ) : (
          <ol className="m-0 list-none divide-y p-0">
            {[...readings].reverse().map((reading) => (
              <li key={reading.day} className="flex items-center gap-3 py-3 first:pt-0">
                <span className="flex-1 first-letter:uppercase">{reading.longDay}</span>
                {reading.value === highest ? <Badge tone="info">Máximo</Badge> : null}
                {reading.value === lowest ? <Badge>Mínimo</Badge> : null}
                <span className="font-semibold text-brand tabular-nums">{valueFormatter.format(reading.value)}</span>
              </li>
            ))}
          </ol>
        )}
        <Button variant="outline" onClick={showQualityWarning}>
          <TriangleAlert aria-hidden="true" />
          Simular advertencia de calidad
        </Button>
      </CardContent>
    </Card>
  )
}

export default Dashboard

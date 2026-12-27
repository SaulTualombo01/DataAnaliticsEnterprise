import {useEffect, useId, useRef, useState, type ComponentProps, type FormEvent, type ReactNode} from 'react';
import {cva} from 'class-variance-authority';
import {cn} from 'cn';
import {m, useReducedMotion} from 'motion/react';
import {ApiError, label, type PageInfo} from './api';
import {useToastManager} from '../../components/ui/toast';
import {RadialBarChart, RadialBar, PolarAngleAxis} from 'recharts';

/** Componentes adaptados de shadcn/ui (MIT); controles nativos y variantes compartidas. */

export function Reveal({children, className, delay = 0}: {children: ReactNode; className?: string; delay?: number}) {
    const reduced = useReducedMotion();
    return <m.div className={className} data-reveal="true" initial={reduced ? false : {opacity: 0, y: 12}}
        animate={{opacity: 1, y: 0}} transition={{duration: reduced ? 0 : .32, delay: reduced ? 0 : delay, ease: [.22, 1, .36, 1]}}>{children}</m.div>;
}

export function useQualityNotice() {
    const [notice, setNotice] = useState('');
    const manager = useToastManager();
    const notify = (message: string) => {
        setNotice(message);
        if (message) manager.add({title: message, type: 'success'});
    };
    return [notice, notify] as const;
}

/** Decoración del valor visible; nunca agrega ni promedia reglas. */
export function MetricGauge({value, tone = 'info'}: {value: number | null; tone?: string}) {
    const reduced = useReducedMotion();
    const colors: Record<string, string> = {good: 'var(--success)', bad: 'var(--danger)', info: 'var(--primary)'};
    const amount = value == null ? 0 : Math.min(100, Math.max(0, value));
    return <div className="metric-gauge relative" aria-hidden="true"><RadialBarChart width={80} height={80} innerRadius="78%" outerRadius="96%" startAngle={90} endAngle={-270} data={[{value:amount,fill:colors[tone] ?? colors.info}]}>
        <PolarAngleAxis type="number" domain={[0,100]} tick={false}/><RadialBar dataKey="value" background={{fill: 'var(--muted)'}} cornerRadius={8} isAnimationActive={!reduced} animationDuration={650}/>
    </RadialBarChart>{value == null ? <span className="absolute inset-0 flex items-center justify-center text-muted-foreground">—</span> : null}</div>;
}

const buttonVariants = cva(
    'ui-button inline-flex min-h-(--button-height) shrink-0 items-center justify-center gap-2 rounded-full px-(--button-pad) py-1.5 leading-tight font-semibold transition-[color,background-color,border-color,scale] duration-200 ease-out active:scale-[0.97] motion-reduce:transition-none disabled:pointer-events-none disabled:opacity-50 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-ring',
    {variants: {variant: {
        primary: 'border border-primary bg-primary text-primary-foreground hover:border-action-hover hover:bg-action-hover hover:text-action-hover-foreground',
        outline: 'border border-border bg-raised text-foreground hover:border-action-hover hover:bg-action-hover hover:text-action-hover-foreground',
        secondary: 'border border-transparent bg-secondary text-secondary-foreground hover:bg-action-hover hover:text-action-hover-foreground',
        destructive: 'border border-destructive/30 bg-raised text-danger hover:border-destructive hover:bg-destructive hover:text-destructive-foreground',
        link: 'border-0 bg-transparent px-0 text-primary underline-offset-4 hover:underline',
        segment: 'border-0 bg-transparent text-muted-foreground not-aria-[current]:hover:text-foreground aria-[current]:text-primary',
        tool: 'tool-tile w-full justify-start gap-3.5 rounded-none border-0 bg-transparent px-0 py-3 text-left font-normal whitespace-normal text-foreground active:scale-100'
    }}, defaultVariants: {variant: 'outline'}}
);

type ButtonVariant = 'primary' | 'outline' | 'secondary' | 'destructive' | 'link' | 'segment' | 'tool';
export function Button({className, variant = 'outline', type, ...props}: ComponentProps<'button'> & {variant?: ButtonVariant}) {
    return <button {...props} type={type} data-slot="button" data-variant={variant} className={cn(buttonVariants({variant}),className)}/>;
}

const control = 'ui-control w-full min-w-0 rounded-lg border border-input bg-raised px-3.5 py-2 text-foreground transition-colors placeholder:text-muted-foreground disabled:cursor-not-allowed disabled:bg-muted disabled:opacity-70 outline-none focus-visible:border-ring focus-visible:ring-3 focus-visible:ring-ring/25 aria-invalid:border-destructive aria-invalid:ring-3 aria-invalid:ring-destructive/20';
export function Input({type, className, ...props}: ComponentProps<'input'>) {
    const check = type === 'checkbox' || type === 'radio';
    return <input {...props} type={type} data-slot="input" className={cn(type === 'hidden' ? '' : check ? 'ui-check size-4.5 shrink-0 cursor-pointer accent-primary focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-ring' : control, className)}/>;
}
export function Select({className, ...props}: ComponentProps<'select'>) {
    return <select {...props} data-slot="native-select" className={cn(control,'cursor-pointer pe-10',className)}/>;
}
export function Textarea({className, ...props}: ComponentProps<'textarea'>) {
    return <textarea {...props} data-slot="textarea" className={cn(control,'min-h-24 resize-y',className)}/>;
}
export function Table({className, ...props}: ComponentProps<'table'>) {
    return <table {...props} data-slot="table" className={cn('ui-table w-full text-left',className)}/>;
}
export function Card({className, ...props}: ComponentProps<'section'>) {
    return <section {...props} data-slot="card" className={cn('surface-card text-card-foreground',className)}/>;
}
export function CardHeader({className, ...props}: ComponentProps<'div'>) {
    return <div {...props} data-slot="card-header" className={cn('panel-header flex flex-wrap items-center justify-between gap-4 px-6 pt-6 pb-4',className)}/>;
}
export function CardContent({className, ...props}: ComponentProps<'div'>) {
    return <div {...props} data-slot="card-content" className={cn('px-6 pb-6',className)}/>;
}
export function CardFooter({className, ...props}: ComponentProps<'div'>) {
    return <div {...props} data-slot="card-footer" className={cn('panel-footer flex flex-wrap items-center justify-between gap-2 border-t border-border',className)}/>;
}

export function FilterPanel({title, children}: {title: string; children: ReactNode}) {
    return <section className="filter-panel surface-card p-6 mb-5" aria-label={title}><div className="filter-heading"><PanelIcon name="search"/><h2>{title}</h2></div>{children}</section>;
}

export function PanelIcon({name, className = ''}: {name: string; className?: string}) {
    const paths: Record<string, string> = {
        panel: 'M5 5h9v9H5z M18 5h9v9h-9z M5 18h9v9H5z M18 18h9v9h-9z',
        evaluations: 'M8 4h12l5 5v19H8z M20 4v6h5 M12 16h9 M12 21h6',
        rules: 'M11 6h16 M11 16h16 M11 26h16 M4 5l2 2 3-4 M4 15l2 2 3-4 M4 25l2 2 3-4',
        incidents: 'M16 4l13 23H3z M16 12v7 M16 23v1',
        database: 'M5 8c0-5 22-5 22 0s-22 5-22 0 M5 8v8c0 5 22 5 22 0V8 M5 16v8c0 5 22 5 22 0v-8',
        chart: 'M5 4v23h24 M10 21v-6 M17 21V9 M24 21V5',
        shield: 'M16 3l11 4v8c0 7-11 14-11 14S5 22 5 15V7z M11 15l4 4 7-8',
        clock: 'M28 16a12 12 0 1 1-24 0 12 12 0 0 1 24 0 M16 8v9l6 3',
        upload: 'M16 22V4 M10 10l6-6 6 6 M5 21v7h22v-7',
        arrow: 'M6 16h20 M18 8l8 8-8 8',
        search: 'M24 14a10 10 0 1 1-20 0 10 10 0 0 1 20 0 M22 22l7 7',
        check: 'M6 16l7 7L27 8',
        close: 'M8 8l16 16 M24 8L8 24'
    };
    return <svg className={`panel-icon ${className}`} viewBox="0 0 32 32" fill="none" stroke="currentColor" strokeWidth="2" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true" focusable="false"><path d={paths[name] ?? paths.database}/></svg>;
}

export function ErrorMessage({error, id}: { error: unknown; id?: string }) {
    if (!error) return null;
    return <div id={id} className="notice notice-danger my-4"
                role="alert">{error instanceof Error ? error.message : 'No se pudo completar la operación.'}{error instanceof ApiError && error.requestId ?
        <small>Referencia: {error.requestId}</small> : null}</div>;
}

export function Status({value, context}: { value: string; context?: 'execution' | 'quality' | 'input' }) {
    const tone = ['PASS', 'RESOLVED', 'ACTIVE'].includes(value) ? 'good' : ['FAIL', 'FAILED', 'CRITICAL', 'HIGH'].includes(value) ? 'bad' : ['EXPIRED', 'DELETED', 'UNAVAILABLE', 'PARTIAL_COVERAGE', 'NOT_EVALUABLE', 'QUEUED', 'OPEN', 'MEDIUM'].includes(value) ? 'warning' : ['RUNNING', 'COMPLETED', 'IN_PROGRESS'].includes(value) ? 'info' : 'neutral';
    const text = context === 'quality' && value === 'PASS' ? 'Cumple reglas seleccionadas' : context === 'quality' && value === 'FAIL' ? 'No cumple reglas seleccionadas' : label(value);
    return <span className={`status ${tone}`} aria-label={text + (context === 'execution' ? ` (${value})` : '')}>{value === 'RUNNING' ? <span className="status-dot" aria-hidden="true"/> : null}{text}{context === 'execution' ? <small className="status-code">{value}</small> : null}</span>;
}

export function InputStatus({value}: {value?: string}) {
    return <Status value={value ?? 'UNKNOWN'} context="input"/>;
}

export function Pagination({info, onPage}: { info?: PageInfo; onPage: (page: number) => void }) {
    return <div className="pagination-controls flex flex-wrap justify-end items-center gap-4 my-4">
        <Button disabled={!info || info.page <= 1} onClick={() => onPage(info!.page - 1)}>Anterior</Button>
        <span role="status" aria-live="polite" aria-atomic="true">Página {info?.page ?? 1} · {info?.returned_count ?? 0} registros{info?.total_count != null ? ` de ${info.total_count.toLocaleString('es-EC')}` : ''}</span>
        <Button disabled={!info?.has_next} onClick={() => onPage(info!.page + 1)}>Siguiente</Button>
    </div>;
}

export function Dialog({title, children, close, variant, busy = false}: { title: string; children: ReactNode; close: () => void; variant?: 'evaluation' | 'evidence'; busy?: boolean }) {
    const ref = useRef<HTMLDialogElement>(null);
    const titleId = useId();
    useEffect(() => {
        const previous = document.activeElement as HTMLElement | null;
        const dialog = ref.current;
        dialog?.showModal();
        return () => {
            dialog?.close();
            if (previous?.isConnected) previous.focus();
        };
    }, []);
    return <dialog ref={ref} className={variant ? `dialog-${variant}` : undefined} aria-labelledby={titleId} onCancel={e => {
        e.preventDefault();
        if (!busy) close();
    }}>
        <div className="dialog-heading flex items-center justify-between gap-4"><div className="dialog-title"><span><PanelIcon name={variant === 'evaluation' ? 'chart' : variant === 'evidence' ? 'shield' : 'evaluations'}/></span><h2 id={titleId}>{title}</h2></div>
            <Button variant="secondary" className="size-9 min-h-9 p-0" aria-label="Cerrar formulario" disabled={busy} onClick={close}><PanelIcon name="close"/></Button>
        </div>
        {children}</dialog>;
}

export function Form({children, submit, label: action = 'Guardar', cancel, variant, cancelLabel = 'Cancelar', submitDisabled = false}: {
    noValidate?: true;
    children?: ReactNode;
    submit: (data: FormData) => Promise<void>;
    label?: string;
    cancel?: () => void;
    cancelLabel?: string;
    submitDisabled?: boolean;
    variant?: 'filters'
}) {
    const [pending, setPending] = useState(false);
    const [error, setError] = useState<unknown>();
    const errorId = useId();

    async function save(e: FormEvent<HTMLFormElement>) {
        e.preventDefault();
        const form = e.currentTarget;
        if (pending || submitDisabled) return;
        if (!form.checkValidity()) {
            const invalid = form.querySelector<HTMLInputElement | HTMLSelectElement | HTMLTextAreaElement>('input:invalid, select:invalid, textarea:invalid');
            form.querySelectorAll<HTMLInputElement | HTMLSelectElement | HTMLTextAreaElement>('input, select, textarea').forEach(field => {
                if (!field.validity.valid) {field.setAttribute('aria-invalid', 'true'); field.setAttribute('aria-describedby', [...new Set([...(field.getAttribute('aria-describedby') ?? '').split(' '), errorId])].filter(Boolean).join(' '));}
            });
            invalid?.focus();
            setError(new Error('Completa los campos obligatorios y revisa su formato.'));
            return;
        }
        setPending(true);
        setError(undefined);
        try {
            await submit(new FormData(form));
        } catch (err) {
            setError(err);
        } finally {
            setPending(false);
        }
    }

    return <form noValidate aria-busy={pending} className={variant === 'filters' ? 'filter-form grid items-end gap-4 lg:grid-cols-[minmax(0,1fr)_auto]' : undefined} onSubmit={save} onInput={e => {
        const field = e.target as HTMLInputElement;
        if (field.validity?.valid) {field.removeAttribute('aria-invalid'); field.setAttribute('aria-describedby', (field.getAttribute('aria-describedby') ?? '').split(' ').filter(id => id !== errorId).join(' '));}
    }}>
        <fieldset className={variant === 'filters' ? 'min-w-0' : undefined} disabled={pending}>{children}</fieldset>
        <ErrorMessage id={errorId} error={error}/>
        <div className={`form-actions flex flex-wrap justify-end gap-2 ${variant === 'filters' ? 'lg:col-start-2' : 'mt-5'}`}>{cancel ?
            <Button type="button" disabled={pending} onClick={cancel}>{cancelLabel}</Button> : null}
            <Button variant="primary" disabled={pending || submitDisabled}
                    aria-busy={pending}>{pending ? <span className="button-spinner" aria-hidden="true"/> : null}{pending ? variant === 'filters' ? 'Aplicando…' : 'Guardando…' : action}</Button>
        </div>
    </form>;
}

export function Loading() {
    return <div className="loading-state" role="status" aria-live="polite"><div className="loading-caption"><span className="loading-spinner" aria-hidden="true"/>Cargando información…</div>
        <div className="skeleton-grid" aria-hidden="true">{[0, 1, 2].map(key => <div className="skeleton-card" key={key}><div className="skeleton skeleton-icon"/><div className="skeleton skeleton-line"/><div className="skeleton skeleton-number"/><div className="skeleton skeleton-line short"/></div>)}</div>
    </div>;
}

import { z } from 'zod';
import { UUID } from '@/shared/errors';
import { CATEGORIAS, CLASIFICACIONES, TIPOS_REGLA, TIPOS_RELACION } from './tipos';

// Mismos límites que ReglasPolitica en el backend; el servidor vuelve a validar todo.
export const motivo = z.string().trim().min(1, 'Indica el motivo del cambio').max(500, 'El motivo admite hasta 500 caracteres');
const uuid = (mensaje: string) => z.string().trim().toLowerCase().refine(v => UUID.test(v), mensaje);

export const esquemaPolitica = z.object({
  name: z.string().trim().min(1, 'Escribe un nombre').max(200, 'El nombre admite hasta 200 caracteres'),
  description: z.string().trim().max(2000, 'La descripción admite hasta 2000 caracteres'),
  category: z.enum(CATEGORIAS, { error: 'Elige una categoría' }),
  owner_id: uuid('Introduce el UUID de un participante del proyecto'),
});

export const esquemaEdicion = esquemaPolitica.extend({ reason: motivo });

export const esquemaRegla = z.object({
  type: z.enum(TIPOS_REGLA, { error: 'Elige un tipo de regla' }),
  parameter: z.enum(CLASIFICACIONES).nullable(),
  reason: motivo,
}).refine(v => v.type !== 'CLASIFICACION_MINIMA' || v.parameter !== null, { path: ['parameter'], message: 'Elige la clasificación mínima' });

export const esquemaActivo = z.object({ asset_id: uuid('Introduce el UUID de un activo del catálogo'), reason: motivo });

/** Relación con el activo abierto: el otro activo es destino u origen. Mismos límites que ServicioLinaje. */
export const esquemaRelacion = (activo: string) => z.object({
  sentido: z.enum(['DESTINO', 'ORIGEN']),
  otro: uuid('Introduce el UUID de un activo del catálogo').refine(v => v !== activo.toLowerCase(), 'Un activo no puede relacionarse consigo mismo'),
  type: z.enum(TIPOS_RELACION, { error: 'Elige el tipo de relación' }),
  description: z.string().trim().max(1000, 'La descripción admite hasta 1000 caracteres'),
  reason: motivo,
});

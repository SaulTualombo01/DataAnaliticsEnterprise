# Manual de uso — Gobierno de datos (M3)

Para las personas que gestionan políticas, revisan el cumplimiento de los activos de datos y consultan
la auditoría de un proyecto. La documentación técnica de la pantalla está en [`Pantalla.md`](Pantalla.md).

## 1. Qué permite hacer

- Definir **políticas de gobierno** (privacidad, retención, clasificación…) con reglas que se pueden
  verificar, y aplicarlas a activos del catálogo.
- Mantener la **ficha de gobierno** de cada activo: su responsable y su clasificación.
- **Evaluar el cumplimiento** de un activo contra sus políticas activas.
- Registrar el **linaje**: de dónde viene cada activo y a qué alimenta.
- Ver las **versiones** de políticas y fichas, y compararlas.
- Consultar la **auditoría** de todo el proyecto.

Nada se borra: retirar una política, una regla o una relación la deja fuera de uso, pero se conserva en
el historial y en sus versiones. Cada cambio pide un **motivo**, que queda en la auditoría.

## 2. Entrar

1. Inicia sesión en la plataforma con tu correo y contraseña.
2. Elige el **proyecto de trabajo**. Sin proyecto, Gobierno muestra «Selecciona un proyecto de trabajo»
   y el botón **Elegir proyecto**.
3. En el menú lateral, pulsa **M3 Gobierno**.

Si aparece «Sin acceso a gobierno en este proyecto», tu función no incluye permisos de gobierno:
solicita una asignación al administrador de tu empresa.

## 3. Qué ve cada función

Las pestañas y botones aparecen según tu función en el proyecto. El servidor vuelve a comprobar el
permiso en cada operación, aunque el botón esté visible.

| Función en el proyecto | Activo | Políticas | Auditoría | Puede cambiar |
|---|:---:|:---:|:---:|---|
| Responsable de gobierno | ✓ | ✓ | ✓ | Todo lo de este manual |
| Gestor de catálogo, analista de calidad, analista de negocio | — | ✓ (consulta) | — | Nada; consultan políticas, fichas, cumplimiento y linaje desde sus módulos |

Una sección sin permiso muestra «Sin permiso» o «Tu función en este proyecto no permite ver esta
sección.» en lugar de datos.

## 4. Pestaña Activo

Muestra todo el gobierno de un activo del catálogo.

### Abrir un activo

Escribe su **Identificador del activo** (el UUID que muestra el catálogo, en minúsculas) y pulsa
**Abrir activo**. Si el formato no es válido, el campo lo avisa antes de enviar.

Arriba verás tres tarjetas: **Cumplimiento**, **Clasificación** y **Responsable**. Debajo, las
**Políticas aplicables** (las activas asociadas al activo), el **Resultado por política**, el
**Linaje**, la **Ficha de gobierno** y el **Historial del activo**.

### Evaluar el cumplimiento

Pulsa **Evaluar ahora**. El resultado del activo es el peor de sus políticas:

| Resultado | Significa |
|---|---|
| Cumple | Todas las reglas de sus políticas activas se cumplen |
| No cumple | Alguna regla falla: falta responsable o clasificación, la clasificación es insuficiente o calidad (M2) no la aprobó |
| Indeterminado | Falta información para decidir: no hay ficha, calidad aún no evaluó el activo o una política no tiene reglas |
| No aplica | El activo no tiene políticas activas |
| Sin evaluar | Todavía nadie lo evaluó |

Cada evaluación se guarda con las versiones de la ficha y de las políticas usadas, y no se puede editar.

### Ficha de gobierno

1. Pulsa **Editar ficha**.
2. **Responsable (UUID de un participante del proyecto)**: escribe el UUID o pulsa **Asignarme**. Debe
   tener una función vigente en el proyecto; se puede dejar vacío.
3. **Clasificación**: Pública, Interna, Confidencial o Restringida (de menos a más sensible), o «Sin definir».
4. **Motivo del cambio** y **Guardar ficha**.

Si no cambiaste nada, la pantalla lo dice y no guarda. Cada cambio crea una versión nueva de la ficha.

### Linaje

El gráfico pone los **orígenes** a la izquierda, el activo abierto al centro y los **destinos** a la
derecha; sobre cada flecha va el tipo de relación. Debajo está la misma información como lista.

- **Mostrar**: orígenes y destinos, solo orígenes o solo destinos.
- **Profundidad**: de 1 a 5 niveles. Si el linaje es muy grande se muestra una parte y la pantalla lo
  avisa; reduce la profundidad para verlo completo.

**Registrar una relación**

1. Pulsa **Registrar relación**.
2. Elige si **el otro activo es origen** o **el otro activo es destino** del activo abierto.
3. Escribe el UUID del otro activo y el **Tipo de relación**:

   | Tipo | Cuándo usarlo |
   |---|---|
   | Copia | El destino es una copia del origen |
   | Transforma | El destino resulta de transformar el origen |
   | Agrega | El destino resume o agrupa datos del origen |
   | Alimenta | El origen se usa para calcular el destino |

4. Descripción (opcional), **Motivo del cambio** y **Guardar relación**.

La pantalla no deja registrar una relación que ya está vigente, ni una que haría volver el linaje al
mismo activo (un ciclo). Para quitar una relación, pulsa **Retirar** junto a ella, escribe el motivo y
confirma con **Retirar relación**.

### Historial del activo

Eventos de todos los módulos sobre el activo, del más reciente al más antiguo.

## 5. Pestaña Políticas

### Buscar

Usa **Buscar por nombre** y los filtros de estado y categoría, y pulsa **Buscar**. La lista se pagina
con **Anterior** y **Siguiente**.

### Crear una política

1. Pulsa **Nueva política**.
2. Completa **Nombre** (hasta 200 caracteres, sin repetir otro vigente del proyecto), **Descripción**
   (opcional, hasta 2000), **Categoría** y **Responsable** (por defecto, tú).
3. Pulsa **Crear política**.

Se crea en **Borrador**. Actívala cuando tenga reglas y activos.

### Ciclo de vida

| Estado | Acciones disponibles |
|---|---|
| Borrador | Activar · Retirar |
| Activa | Desactivar |
| Inactiva | Reactivar · Retirar |
| Retirada | Ninguna: queda solo para consulta |

Solo las políticas **activas** cuentan al evaluar el cumplimiento. Cada cambio de estado pide motivo.

### Detalle de una política

Pulsa **Ver detalle** en una fila. Tiene tres secciones:

- **Datos**: **Editar datos** permite cambiar nombre, descripción, categoría y responsable.
  **Guardar cambios** envía solo lo que cambiaste.
- **Reglas**: **Agregar regla** con uno de estos tipos:

  | Regla | El activo cumple si… |
  |---|---|
  | Exige un responsable | Su ficha tiene responsable |
  | Exige una clasificación | Su ficha tiene cualquier clasificación |
  | Clasificación mínima | Su clasificación es igual o más sensible que el nivel elegido |
  | Calidad aprobada | Calidad (M2) aprobó el activo |

  Sin reglas, la política es solo documental y su resultado queda indeterminado. **Quitar** retira una regla.
- **Activos asociados**: **Asociar activo** con su UUID; **Retirar** lo quita de la política.

### Versiones

En el detalle de una política (y en la ficha del activo) pulsa **Ver versiones**:

- Cada versión muestra fecha, autor y motivo; la actual está marcada como **Vigente**.
  **Ver contenido** muestra lo que se guardó.
- **Comparar**: elige **Desde** y **Hasta** (dos versiones distintas). La tabla muestra cada campo
  agregado, eliminado o modificado, con su valor **Antes** y **Después**.

## 6. Pestaña Auditoría

Registro común de la plataforma: catálogo, calidad, gobierno, analítica y administración del proyecto.

- Filtra por **Acción**, resultado (Correcto, Fallido, Denegado) y fechas **Desde** / **Hasta**, y
  pulsa **Filtrar**.
- El gráfico resume los eventos por día de la página actual, según su resultado.
- La tabla muestra fecha, acción, actor, recurso y resultado. Los eventos no se pueden editar ni borrar.

## 7. Avisos frecuentes

| Aviso | Qué hacer |
|---|---|
| «Otra persona cambió la política. Actualiza la lista y vuelve a intentarlo.» | Alguien guardó antes que tú. Vuelve a abrir la política y repite el cambio |
| «El responsable debe tener una función vigente en el proyecto.» | Elige a un participante del proyecto o pide que le asignen una función |
| «La política está retirada y ya no admite cambios.» | Es definitivo; crea una política nueva si la necesitas |
| «El activo no existe en el catálogo de M1 de este proyecto.» | Revisa el UUID o registra antes el activo en el catálogo |
| «Esa relación crearía un ciclo: el linaje no puede volver al mismo activo.» | Revisa el sentido de la relación |
| «Esa relación ya está registrada y vigente.» | No hace falta registrarla otra vez |
| «No cambiaste ningún dato.» | No hay nada que guardar |
| Error de red con **Volver a intentar** | Comprueba tu conexión y pulsa el botón |
| «Referencia para soporte: …» | Copia esa referencia y envíala a soporte; identifica tu petición en el servidor |

Si la sesión vence, la plataforma te pide volver a iniciar sesión.

## 8. Modo demostración

Para conocer la pantalla sin servidor ni datos reales:

```powershell
cd Frontend
npm ci
npm run dev:demo
```

Abre `http://127.0.0.1:5173/` y elige **M3 Gobierno**. Usa datos sintéticos; no son datos del negocio.

## 9. Limitaciones actuales

- Hasta que el catálogo de M1 se conecte a M3, con el servidor real la pestaña Activo, asociar activos y
  registrar linaje responden que el activo no existe. En modo demostración funcionan completos.
- La regla «Calidad aprobada» depende de M2; mientras no esté conectado, el resultado queda indeterminado.

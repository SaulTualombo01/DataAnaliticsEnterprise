# Tipos de reglas para CSV anteriores

Fecha: 2 de diciembre de 2026. Estado: aceptado.

Los primeros CSV se importaban con todas sus columnas declaradas como TEXT.
La validación estricta posterior bloqueaba correo y rango numérico, aunque el
archivo conservado contuviese esas columnas. Exigir otra carga duplicaba el
activo y separaba innecesariamente sus reglas e historial.

V62 conserva `column_types`, contenido, identidad y versiones originales.
Añade `types_confirmed`: las nuevas importaciones con tipos explícitos los
respetan. Las anteriores, sin confirmación registrada, pueden resolver tipos
para reglas sobre su CSV conservado, reutilizando el perfilador existente.
Los errores de las celdas se conservan. Identificadores y ceros iniciales se
protegen de la conversión automática; las columnas de edad se reconocen aun
cuando contengan edades mal escritas, para poder detectar esas incidencias.

La lectura del archivo seleccionado publica `scope.rule_column_types` como
información derivada; `scope.column_types` mantiene la declaración original.
La lista de activos no descifra ni perfila todos los archivos. El frontend
espera la lectura individual y utiliza su perfil antes de habilitar reglas.
Solo se requiere permiso de consulta de resultados para obtener estos metadatos;
no se entregan celdas ni evidencia en esta operación.

Cada nueva evaluación congela `input_profiles` para el CSV y sus referencias.
El trabajador, los detalles y la evidencia usan ese perfil. Una evaluación
anterior, sin perfil congelado, sigue usando sus declaraciones originales.
Así, resolver tipos actuales no reinterpreta resultados ni evidencia históricos.
Los CSV caducados conservan sus metadatos y no se intentan descifrar.

No se añade un editor global de tipos ni se reescriben resultados históricos.
Una sugerencia semántica no garantiza el significado empresarial de una columna;
las importaciones nuevas permiten revisar y confirmar los tipos explícitamente.

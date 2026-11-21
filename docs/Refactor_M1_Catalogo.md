# Estructura de M1: Catalogo

Fecha: 16 de noviembre de 2026. Rama: modulo1_catalogo.

M1 conserva sus responsabilidades y capas; su carpeta y namespace Java pasan de
catalogo a Catalogo, con la capitalización solicitada. La raíz Maven continúa
siendo DataAnaliticsEnterprise/Backend/src/main/java.

```text
org/dataanaliticsent/
├── DataAnaliticsEnterprise.java
└── Catalogo/
    ├── CatalogoApi.java
    ├── DescubrimientoPostgresApi.java
    ├── ConflictoCatalogoException.java
    ├── DescubrimientoFallidoException.java
    └── internal/
        ├── aplicacion/
        ├── dominio/
        ├── infraestructura/
        └── presentacion/
```

El árbol muestra M1 y el punto de entrada durante el refactor original.
Actualización20/11/2026: TroncoComun ya se integró como módulo hermano;
ver Integracion_M0_M1.md. No se trasladan componentes TC dentro de Catalogo.

La clase principal sigue siendo org.dataanaliticsent.DataAnaliticsEnterprise;
Spring Boot detecta Catalogo por ser un paquete descendiente. Las pruebas de
M1 replican esta organización en Backend/src/test/java/org/dataanaliticsent/Catalogo.

Las fachadas públicas son org.dataanaliticsent.Catalogo.CatalogoApi y
org.dataanaliticsent.Catalogo.DescubrimientoPostgresApi. Al integrar este cambio,
los consumidores Java deben actualizar imports de org.dataanaliticsent.catalogo
a org.dataanaliticsent.Catalogo y recompilar. Los otros módulos deben consumir
estas fachadas, sin importar clases de Catalogo.internal.

Este cambio no modifica firmas de operaciones, endpoints HTTP, permisos,
esquema PostgreSQL catalogo, datos, migraciones ni configuración del frontend.
Las credenciales y variables de conexión no cambian. Después de mover paquetes,
realizar una compilación limpia o Rebuild Project en IntelliJ y reiniciar el backend.

## Verificación

Con JDK 24 y destino Java 23, desde la raíz de este worktree:

```powershell
python tools/verificar_postgres.py
```

El verificador prepara bases temporales separadas para plataforma, migraciones
y origen; ejecuta Maven clean verify con el perfil postgres-it y comprueba el
arranque HTTP del JAR. Detiene el clúster temporal al terminar. Para M1 se usa
este verificador, porque también prepara los metadatos del origen de prueba.

## Cierre del refactor

El 18 de noviembre de 2026 se verificó y preparó este refactor para un commit
propio en modulo1_catalogo. Git registra explícitamente los renombrados
catalogo→Catalogo mediante carpetas temporales dentro del worktree, tanto en
producción como en pruebas; incluye los cuatro .gitkeep de las capas.
El árbol versionado conserva Catalogo y sus packages coincidentes para Linux.

Se comprobó que los 35 archivos Java solo cambian namespace/imports. No se
alteran comportamientos, migraciones, permisos ni contenido de los contratos
HTTP. README, contrato Java y guard del verificador TC reflejan la nueva ruta.

Verificación limpia con JDK24/release23 y PostgreSQL18.4 temporal:
163 pruebas, cero fallos/errores/omisiones; JAR ejecutable y respuesta401
anónima comprobados. Clases Catalogo presentes en el JAR y namespace anterior
ausente. OpenAPI/JSON Schema, ejemplos y respuestas HTTP reales validados.
El JAR y clúster temporales quedaron detenidos; bases existentes intactas.

No se integró el M0 reciente ni se hizo push. Los imports compartidos antiguos
se adaptarán al integrar TroncoComun, como tarea posterior. La colisión de
V4 con M4/main se concilia por separado antes de la integración conjunta.

## Integración posterior — 20/11/2026

La integración descrita en Integracion_M0_M1.md incorpora M0 7f3080b y sustituye
el pendiente anterior: los imports compartidos de Catalogo ya usan TroncoComun.
La capitalización Catalogo se conserva y la clase principal sigue siendo hermana
de ambos módulos. No se renumeran migraciones ni cambian contratos HTTP M1.

# FormsPilot

> **English:** command-line tools to work with Oracle Forms modules without opening Forms
> Builder: extract PL/SQL to text files, read and edit program units, triggers and alerts,
> compare two versions of a module, and compile on a Linux server. Requires your own licensed
> Oracle Forms installation. Commands, messages and documentation are in Spanish.

Herramientas de línea de comandos para trabajar con módulos de Oracle Forms (`.fmb`, `.pll`)
sin abrir Forms Builder.

- **Extraer** el PL/SQL de todos los módulos de una carpeta a archivos de texto.
- **Leer y modificar** program units, triggers, alertas y propiedades de bloques, items, ventanas y
  canvas desde la consola.
- **Comparar** dos versiones (por ejemplo DEV y PROD) con un formato uniforme, en WinMerge.
- **Desplegar**: subir un módulo a un servidor Linux, compilarlo allá y copiar el ejecutable.

El proyecto tiene dos partes: `OracleFormsPLSQLExtractor.jar` (Java, en `src/`), que lee y
escribe los módulos, y [`formstool`](python/README.md) (Python, en `python/`), que lo usa para
extraer, formatear y comparar.

## Requisitos

- Windows con Oracle Forms instalado. `frmcmp` y la carpeta `bin` del Oracle Home deben estar
  en el `PATH`.
- JDK 1.8.
- Python 3.8 o superior, para el instalador y `formstool`.
- WinMerge, solo para `formstool comparar`.
- WinSCP, solo para `deploy`.

## Instalar

Este repositorio **no incluye software de Oracle**. El instalador lo toma de sus propias
instalaciones; no descarga nada.

Clone el repositorio o, si no usa git, descargue el ZIP desde GitHub (*Code > Download ZIP*, o el
archivo *Source code (zip)* de una versión en *Releases*) y descomprímalo completo en una carpeta.
Después haga doble clic en `instalar.bat` o ejecútelo desde una consola:

```bat
instalar.bat
```

Paso a paso, el instalador:

1. Busca el JDK y le pide confirmarlo.
2. Copia a `lib/` los dos jars necesarios, o le pregunta dónde están:

   | Archivo              | De dónde sale                                            |
   |----------------------|----------------------------------------------------------|
   | `frmjdapi.jar`       | Oracle Forms: `<ORACLE_HOME>\jlib\frmjdapi.jar`          |
   | `dbtools-common.jar` | SQL Developer o SQLcl para Java 8, como la versión 19.1 |

3. Compila y crea `dist\OracleFormsPLSQLExtractor.jar`.
4. Comprueba que el programa arranca y carga la biblioteca de Forms.
5. Revisa si están `frmcmp`, WinMerge y WinSCP, y ofrece guardar `FORMS_JAVA`.

Para recompilar después de un cambio, sin preguntas: `instalar.bat --si`. También puede abrir la
carpeta como proyecto en NetBeans, con los dos jars ya en `lib/`.

Con Claude Code, abra esta carpeta y pida "ayúdame a instalar FormsPilot": el skill
[instalar-formspilot](.claude/skills/instalar-formspilot/SKILL.md) guía el proceso y ayuda a
resolver los errores.

No publique la carpeta `dist/`: contiene los jars de Oracle.

## Uso

Sin argumentos extrae todos los `.fmb` y `.pll` de la carpeta actual. Con argumentos trabaja
sobre un módulo:

```
java -jar OracleFormsPLSQLExtractor.jar
java -jar OracleFormsPLSQLExtractor.jar list  libreria.pll
java -jar OracleFormsPLSQLExtractor.jar read  forma.fmb MI_PROCEDIMIENTO salida.sql
java -jar OracleFormsPLSQLExtractor.jar write forma.fmb MI_PROCEDIMIENTO cambio.sql
```

`write`, `create`, `apply`, `write-props`, `inherit-props` y los comandos que escriben triggers y
alertas modifican el módulo. Trabaje sobre archivos con respaldo o control de versiones. La
extracción borra y vuelve a crear una carpeta con el nombre de cada módulo.

Con Claude Code también puede pedir estas tareas en sus palabras, por ejemplo "cambia este trigger" o
"compara DEV y PROD": el skill [usar-formspilot](.claude/skills/usar-formspilot/SKILL.md) indica qué
comando usar y qué confirmar antes de modificar o desplegar.

## Documentación

- [Referencia de comandos](docs/comandos.md): todos los comandos, los archivos que genera la
  extracción y las limitaciones conocidas.
- [formstool](python/README.md): comparar y formatear carpetas.
- [Arquitectura](docs/arquitectura.md): cómo está hecho, para quien quiera modificarlo.

## Variables de entorno

| Variable            | Para qué sirve                                                           |
|---------------------|--------------------------------------------------------------------------|
| `FORMS_USERID`      | `usuario/clave@base` para compilar con base de datos; si falta, se pide   |
| `FORMS_DEPLOY_SITE` | sitio guardado de WinSCP (la clave del servidor queda en WinSCP)          |
| `FORMS_DEPLOY_DIR`  | carpeta de compilación en el servidor                                    |
| `FORMS_DEPLOY_ROOT` | dónde buscar los ejecutables; por defecto, la carpeta que contiene a la de compilación |
| `WINSCP_COM`        | ruta de `WinSCP.com`, si no está en la ubicación habitual                 |

## Preparar el servidor para `deploy`

`deploy` ejecuta uno de estos scripts, que usted debe crear en `FORMS_DEPLOY_DIR`:

| Script        | Módulo | Debe generar |
|---------------|--------|--------------|
| `compilaf.sh` | `.fmb` | `.fmx`       |
| `compilal.sh` | `.pll` | `.plx`       |
| `compilam.sh` | `.mmb` | `.mmx`       |

Cada uno recibe el nombre del archivo y se ejecuta dentro de esa carpeta. La compilación se da
por buena si el ejecutable existe y no está vacío; si no, se muestra el `.err` o el final de la
salida. Ejemplo de `compilaf.sh`, para adaptar a su instalación:

```sh
#!/bin/sh
# FORMS_USERID (usuario/clave@base) se define en el perfil del usuario del servidor.
frmcmp_batch.sh module="$1" module_type=form userid="$FORMS_USERID" batch=yes
```

Para los otros dos cambie `module_type` a `library` o `menu`. Al pasar la credencial como
argumento, otros usuarios del servidor pueden verla con `ps` mientras compila: use una cuenta
con los permisos mínimos.

## Licencia

[Apache License 2.0](LICENSE). Copyright 2026 rmatamoros.

`lib/CopyLibs/` contiene una tarea de compilación de
[Apache NetBeans](https://netbeans.apache.org/), también bajo Apache License 2.0.

Proyecto independiente, sin afiliación ni respaldo de Oracle. Oracle y Java son marcas
registradas de Oracle y/o sus filiales. El uso de Oracle Forms y de sus bibliotecas se rige por
la licencia que usted tenga con Oracle.

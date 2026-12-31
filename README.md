# fmbPilot

**Herramientas para Oracle Forms (`.fmb` y `.pll`).** Hasta la versión 1.1.0 se llamó FormsPilot.

**Página web:** [español](https://rmatamoros.github.io/fmbPilot/) · [English](https://rmatamoros.github.io/fmbPilot/en/)

> **English:** command-line tools to work with Oracle Forms modules without opening Forms
> Builder: extract PL/SQL to text files, read and edit program units, triggers and alerts,
> compare two versions of a module, and compile on a Linux server. Requires your own licensed
> Oracle Forms installation. Commands, messages and documentation are in Spanish.

Herramientas de línea de comandos para trabajar con módulos de Oracle Forms (`.fmb`, `.pll`)
sin abrir Forms Builder.

- **Extraer** el PL/SQL de todos los módulos de una carpeta a archivos de texto.
- **Leer** también menús (`.mmb`) y librerías de objetos (`.olb`), sin modificarlos.
- **Leer y modificar** program units, triggers, alertas y propiedades de bloques, items, ventanas y
  canvas desde la consola.
- **Comparar** dos versiones (por ejemplo DEV y PROD) con un formato uniforme, en WinMerge.
- **Desplegar**: subir un módulo a un servidor Linux, compilarlo allá y copiar el ejecutable.

El proyecto tiene dos partes: `OracleFormsPLSQLExtractor.jar` (Java, en `src/`), que lee y
escribe los módulos, y [`formstool`](python/README.md) (Python, en `python/`), que lo usa para
extraer, formatear y comparar.

## Versiones probadas

| Componente | Versión probada |
|------------|-----------------|
| Oracle Forms | 12c (12.2.1.4), 64 bits |
| JDK | 8 (1.8.0_202), 64 bits |
| Sistema | Windows 11 |

Otras versiones de Forms pueden funcionar, pero no se han probado. Si usa una, cuente el resultado en
[Issues](https://github.com/rmatamoros/fmbPilot/issues).

## Instalar

Este repositorio **no incluye software de Oracle**. El instalador lo toma de sus propias
instalaciones; no descarga bibliotecas de Oracle. Descargue `fmbPilotInstaller.exe` de la última
versión publicada en GitHub y ejecútelo:

```bat
fmbPilotInstaller.exe
```

La interfaz solicita las carpetas del JDK, Oracle Home de Forms y destino. El instalador descarga
el ZIP de fuentes de esa versión, copia `frmjdapi.jar` desde `<ORACLE_HOME>\jlib\`, compila y
verifica el programa, e instala `formstool.exe`, el JAR y la biblioteca Oracle. Al terminar elimina
la copia temporal de los fuentes. No requiere Python instalado. Sí requiere Windows, un JDK
compatible con Forms y una instalación local de Oracle Forms. No hace falta agregar Forms al `PATH`:
`formstool.exe` usa el JDK y el Oracle Home elegidos, guardados en `FORMS_JAVA.txt` y
`FORMS_HOME.txt` junto al ejecutable. Si ejecuta el JAR directamente con `java -jar`, la carpeta
`bin` de Forms sí debe estar en el `PATH`.

Para actualizar una instalación de FormsPilot, indique su misma carpeta: el instalador reemplaza los
archivos y la entrada anterior de Windows.

Para desinstalar, use **Aplicaciones instaladas** de Windows o ejecute `desinstalar.bat` en la carpeta
de instalación. Solo borra los archivos que copió el instalador.

Para publicar una versión, actualice `__version__` en `python/formstool/__init__.py` y use el tag
correspondiente, por ejemplo `v1.2.0`; si no coinciden, el workflow falla.
El instalador se construye y adjunta automáticamente al publicar una versión. Después de
publicarla, espere a que termine el workflow de Windows para que aparezca `fmbPilotInstaller.exe`
entre sus assets. Publíquela como versión normal: el workflow no procesa las preliminares
(*prerelease*). Para ensayar antes, ejecute el workflow a mano desde Actions: prueba, construye y
deja el instalador como artefacto, sin publicarlo.

Desde la carpeta elegida, ejecute comandos con `formstool.exe`, por ejemplo:

```bat
formstool.exe list C:\trabajo\forma.fmb
```

Para instalar desde un clon o recompilar durante el desarrollo, siguen disponibles los comandos:

```bat
instalar.bat
instalar.bat --si
```

Estos comandos requieren Python 3.8 o superior. El ejecutable instalado usa el JDK elegido durante
la instalación. WinMerge sigue siendo necesario para `formstool comparar`; WinSCP, para `deploy`.

Con Claude Code, abra esta carpeta y pida "ayúdame a instalar fmbPilot": el skill
[instalar-fmbpilot](.claude/skills/instalar-fmbpilot/SKILL.md) guía el proceso y ayuda a
resolver errores al instalar desde el repositorio.

No publique la carpeta `dist/`: contiene los jars de Oracle.

## Uso

Sin argumentos extrae todos los `.fmb`, `.pll`, `.mmb` y `.olb` de la carpeta actual. Con argumentos trabaja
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
"compara DEV y PROD": el skill [usar-fmbpilot](.claude/skills/usar-fmbpilot/SKILL.md) indica qué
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

## Política de firma de código

Los ejecutables todavía no están firmados; se prepara la solicitud a SignPath Foundation. La
[política de firma](docs/politica-de-firma.md) indica qué se firmará, quiénes son los responsables, a
qué se conecta el programa y qué cambia en el equipo.

## Seguridad

Para reportar una vulnerabilidad en privado o comprobar la procedencia del instalador, vea
[SECURITY.md](SECURITY.md).

## Licencia

[Apache License 2.0](LICENSE). Copyright 2026 rmatamoros.

`lib/CopyLibs/` contiene una tarea de compilación de
[Apache NetBeans](https://netbeans.apache.org/), también bajo Apache License 2.0.

Proyecto independiente, sin afiliación ni respaldo de Oracle. Oracle y Java son marcas
registradas de Oracle y/o sus filiales. El uso de Oracle Forms y de sus bibliotecas se rige por
la licencia que usted tenga con Oracle.

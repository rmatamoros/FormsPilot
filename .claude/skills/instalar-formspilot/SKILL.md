---
name: instalar-formspilot
description: Use when someone wants to install, set up, build or recompile FormsPilot on Windows, or when instalar.bat, instalar.py or formstool fails with a missing JDK or frmjdapi.jar, UnsatisfiedLinkError, frmjapi, frmcmp or FORMS_JAVA error. También para "instalar", "compilar" o "no arranca".
---

# Instalar FormsPilot

El instalador gráfico `FormsPilotInstaller.exe` (en los assets de una versión publicada) descarga
las fuentes de esa versión, copia el jar de Oracle de la instalación local, compila y elimina la
copia temporal de fuentes. `instalar.py`/`instalar.bat` siguen disponibles para desarrollo y
recompilación. Responda en el idioma de la persona.

## Pasos

1. **Confirme el equipo.** Debe ser Windows con Oracle Forms instalado. En otro sistema se puede
   compilar, pero la verificación falla porque no existe la biblioteca nativa de Forms: dígalo.
2. **Reúna JDK y Oracle Forms**. La interfaz gráfica no requiere Python; el instalador desde el
   repositorio sí:

   | Necesita | Dónde buscar |
   |----------|--------------|
   | JDK 1.8 | `FORMS_JAVA`, `JAVA_HOME`, `C:\Program Files\Java\jdk1.8*` |
   | Oracle Home de Forms | `ORACLE_HOME`, o la carpeta que contiene `bin\frmcmp.exe` (`where frmcmp`) |
   | `frmjdapi.jar` | `<ORACLE_HOME>\jlib\` |
   Si no encuentra algo, pregunte la ruta.
3. **Ejecute el instalador.**
   - Si está disponible, la persona ejecuta `FormsPilotInstaller.exe` y selecciona JDK, Oracle Home
     y carpeta destino. Compruebe los mensajes de la bitácora.
   - Para instalar o recompilar desde el repositorio, use `instalar.bat`; requiere Python 3.8+.
     Sin interacción, copie el jar a `lib\` y use `python instalar.py --si`.
4. **Compruebe con una copia** de un módulo, nunca con el original:
   Use `formstool.exe list <copia.fmb>` en la instalación gráfica, o
   `python\formstool.bat list <copia.fmb>` desde el repositorio. Debe mostrar los program units.
   Para desinstalar la versión gráfica: **Aplicaciones instaladas** o `desinstalar.bat` en su carpeta.
5. **Informe** qué quedó funcionando, qué programas opcionales faltan y qué no se probó.

La instalación está completa cuando el instalador termina correctamente **y** funciona el paso 4.

## Errores

| Mensaje | Causa y solución |
|---------|------------------|
| `No se encontro Python` | Solo aplica al instalador del repositorio: falta en el `PATH` o es el alias de Microsoft Store |
| `No se encontró: Carpeta del JDK` | Hay un JRE y no un JDK, o está en otra carpeta. Debe tener `bin\javac.exe` |
| `AVISO: Forms trabaja con Java 8` | Se eligió otro JDK. Indique el 1.8 |
| `no pudo cargar la biblioteca nativa de Forms (frmjapi)` | Con `formstool.exe`: revise la ruta de `FORMS_HOME.txt`, junto al ejecutable. Desde el repositorio: falta `<ORACLE_HOME>\bin` en el `PATH`. En ambos: Java y Forms pueden no ser de los mismos bits. Vea los de Java con `java -XshowSettings:properties -version` (`sun.arch.data.model`) |
| `Falló la creación del jar` | Suele estar en uso: cierre los programas que ejecuten `formstool` o el jar |
| `FALTA frmcmp` | Solo impide modificar `.pll`. Agregue `<ORACLE_HOME>\bin` al `PATH` |
| `FALTA WinMergeU` o `WinSCP.com` | Opcionales: `comparar` y `deploy`. Si están en otra carpeta, defina `WINMERGE` o `WINSCP_COM` |

Después de cambiar el `PATH` o una variable permanente hay que abrir una consola nueva.

## Reglas

- **Jars de Oracle:** solo de instalaciones de la persona. No los descargue de otros sitios ni los
  agregue a git; `lib/` y `dist/` contienen software con licencia de Oracle.
- **Variables permanentes y `PATH`:** muestre el cambio y espere un sí. Edite el `PATH` del usuario
  desde la configuración de Windows; `setx PATH "%PATH%;..."` puede truncarlo.
- **Claves:** no pida `FORMS_USERID` en el chat; instalar no la necesita. La persona la define en su
  equipo o la escribe cuando el programa la pida.
- **`deploy`:** queda fuera de la instalación. La preparación del servidor está en el `README.md`.

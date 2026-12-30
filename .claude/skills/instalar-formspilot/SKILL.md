---
name: instalar-formspilot
description: Use when someone wants to install, set up, build or recompile FormsPilot on Windows, or when instalar.bat, instalar.py or formstool fails with a missing JDK, frmjdapi.jar, dbtools-common.jar, UnsatisfiedLinkError, frmjapi, frmcmp or FORMS_JAVA error. También para "instalar", "compilar" o "no arranca".
---

# Instalar FormsPilot

El instalador (`instalar.py`, que `instalar.bat` abre) hace todo el trabajo. Su papel es reunir lo
que necesita, ejecutarlo y resolver lo que falle. Responda en el idioma de la persona.

## Pasos

1. **Confirme el equipo.** Debe ser Windows con Oracle Forms instalado. En otro sistema se puede
   compilar, pero la verificación falla porque no existe la biblioteca nativa de Forms: dígalo.
2. **Reúna lo que falta**, sin instalar ni descargar nada:

   | Necesita | Dónde buscar |
   |----------|--------------|
   | Python 3.8+ | `python --version` |
   | JDK 1.8 | `FORMS_JAVA`, `JAVA_HOME`, `C:\Program Files\Java\jdk1.8*` |
   | Oracle Home de Forms | `ORACLE_HOME`, o la carpeta que contiene `bin\frmcmp.exe` (`where frmcmp`) |
   | `frmjdapi.jar` | `<ORACLE_HOME>\jlib\` |
   | `dbtools-common.jar` | dentro de SQL Developer o SQLcl; debe servir para Java 8, como el de SQL Developer 19.1 |

   Si no encuentra algo, pregunte la ruta.
3. **Ejecute el instalador.**
   - La persona lo ejecuta: `instalar.bat`, y Enter acepta cada ruta sugerida.
   - Usted lo ejecuta: su consola no puede contestar preguntas. Copie los dos jars a `lib\` y use
     `python instalar.py --si`. Para elegir otro JDK, defina `FORMS_JAVA` con la ruta de su
     `java.exe` solo para ese comando.
4. **Compruebe con una copia** de un módulo, nunca con el original:
   `python\formstool.bat list <copia.fmb>`. Debe mostrar los program units.
5. **Informe** qué quedó funcionando, qué programas opcionales faltan y qué no se probó.

La instalación está completa cuando el instalador termina en `Listo` **y** funciona el paso 4.

## Errores

| Mensaje | Causa y solución |
|---------|------------------|
| `No se encontro Python` | Falta en el `PATH`. Si se abre Microsoft Store, `python` es solo el acceso directo de Windows: instale Python |
| `No se encontró: Carpeta del JDK` | Hay un JRE y no un JDK, o está en otra carpeta. Debe tener `bin\javac.exe` |
| `AVISO: Forms trabaja con Java 8` | Se eligió otro JDK. Indique el 1.8 |
| `exige Java 11 y Forms trabaja con Java 8` | `dbtools-common.jar` demasiado nuevo. Use uno anterior; si el rechazado está en `lib\`, reemplácelo |
| `no pudo cargar la biblioteca nativa de Forms (frmjapi)` | Falta `<ORACLE_HOME>\bin` en el `PATH`, o Java y Forms no son de los mismos bits. Vea los de Java con `java -XshowSettings:properties -version` (`sun.arch.data.model`) |
| `Falló la compilación` | Lea el primer error de `javac`. Si señala `oracle.dbtools`, el jar es de una versión incompatible |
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

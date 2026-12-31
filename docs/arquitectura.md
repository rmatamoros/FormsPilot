# Arquitectura

Para quien quiera entender o modificar el código. El uso está en [comandos.md](comandos.md).

```
formstool (Python)  ──►  OracleFormsPLSQLExtractor.jar  ──►  JDAPI   ──►  .fmb / .pll / .mmb / .olb
   formatea, compara             │
                                 ├──►  frmcmp              regenera los .pll
                                 └──►  WinSCP  ──►  servidor Linux (deploy)
```

JDAPI, la interfaz de Oracle para leer y modificar módulos de Forms, solo existe para Java. Por
eso todo acceso a un módulo pasa por el jar y Python se ocupa del flujo.

## Java (`src/oracleformsplsqlextractor/`)

| Clase | Responsabilidad |
|-------|-----------------|
| `OracleFormsPLSQLExtractor` | Punto de entrada. Con argumentos llama a `ProgramUnitTool`; sin ellos, extrae la carpeta actual |
| `ProgramUnitTool` | Comandos sobre program units, triggers, alertas y propiedades; compilación y guardado |
| `ModuleCode` | Reúne el código de menús `.mmb` y librerías de objetos `.olb`, que solo se leen |
| `DeployTool` | Comando `deploy`: arma la orden remota y la ejecuta con WinSCP |
| `SQLFormatter` | Normalización canónica del PL/SQL extraído; el formateo avanzado se hace en Python |
| `XmlExporter` | Exporta el módulo completo a XML; Forms2XML no admite `.pll` |
| `ChildObjects` | Recorre con los metadatos de JDAPI los objetos hijos que no tienen un tratamiento propio y los exporta |
| `PropertyReader` | Lee las propiedades de cualquier objeto de JDAPI como texto |
| `FileHelper` | Escritura y limpieza de archivos |

## Python (`python/formstool/`)

| Módulo | Responsabilidad |
|--------|-----------------|
| `cli.py` | Comandos propios; cualquier otro lo pasa al jar |
| `jar.py` | Ubica Java y el jar, y los ejecuta, en paralelo si hay varias carpetas |
| `plsql_format.py` | Formateador de PL/SQL basado en tokens |

## Decisiones de diseño

- **Las librerías no se guardan con JDAPI**, porque no lo permite. Se arma un `.pld` con el texto
  de todos los program units, `frmcmp` genera un `.pll` nuevo y solo reemplaza al original si
  contiene exactamente lo esperado y compila. El `.pld` usa la codificación ANSI de Windows, así
  que un carácter que no exista en ella detiene la operación.
- **Los program units homónimos se extraen por separado.** Si sus nombres de archivo chocan, se
  agrega el tipo y, si hace falta, un número; el `.sql` y el `.pu` de cada unidad conservan el mismo nombre base.
- **Hay dos formateadores.** El de Java da un formato estable a la extracción. El de Python
  uniforma además los identificadores entre las dos carpetas comparadas, y copia el archivo sin
  cambios si el resultado no conserva los mismos tokens.
- **En un `.olb` se entra en los grupos de objetos.** Un grupo solo tiene referencias; el objeto real, con
  la mayor parte del código, no aparece en ningún otro lugar de la librería. En una forma no hace falta,
  porque ese objeto ya se recorre por su cuenta.
- **JDAPI se apaga una sola vez**, al terminar. Apagarlo entre módulos puede hacer fallar la
  siguiente apertura o tumbar la JVM.
- **Las órdenes remotas de `deploy` solo aceptan caracteres seguros** en archivos y carpetas,
  porque se insertan en una orden de shell. Mantenga esas validaciones.
- **Las credenciales no se muestran.** Los errores de conexión omiten el mensaje de JDAPI y
  `deploy` oculta `userid=` en la salida del servidor.

## Pruebas

```
cd python
python -m unittest discover -s tests -t .
```

Cubren el formateador de Python y parte del instalador, y no necesitan Forms. No hay pruebas automáticas del código
Java: pruebe los cambios en Windows, con copias de una forma y de una librería.

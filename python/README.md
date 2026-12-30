# formstool

Herramienta en Python para trabajar con Oracle Forms sin abrir Forms Builder.
Todo lo que lee o escribe `.fmb` / `.pll` lo hace `OracleFormsPLSQLExtractor.jar`
(JDAPI solo existe para Java); Python se encarga del flujo: extraer, formatear el
PL/SQL y comparar en WinMerge.

Al ejecutar desde el repositorio requiere Python 3.8 o superior, sin paquetes adicionales. El
`formstool.exe` distribuido por el instalador incluye Python; en ambos casos se requiere lo mismo
que el jar (JDK 1.8 e instalación de Forms).

## Uso

Desde esta carpeta (o con `python\` en el PATH):

```
formstool comparar                      extrae DEV y PROD, formatea y abre WinMerge
formstool comparar DEV SVN              otras dos carpetas de C:\temp\PLSQL_BLOCK_TEXT
formstool comparar --sin-extraer        solo vuelve a formatear y comparar
formstool extraer C:\temp\PLSQL_BLOCK_TEXT\DEV
formstool formatear DEV DEV_FMT PROD PROD_FMT
formstool list C:\ruta\libreria.pll     cualquier comando del jar pasa tal cual
formstool deploy C:\ruta\forma.fmb
```

`comparar` extrae las dos carpetas al mismo tiempo (una JVM por carpeta) y guarda la
salida del jar en `<carpeta>_extraccion.log`; en pantalla solo muestra el avance y, si
algo falla, las últimas líneas del log. El resultado queda en `<carpeta>_FMT` (por ejemplo
`DEV_FMT` y `PROD_FMT`); los archivos extraídos no se modifican. `extraer` con varias
carpetas también las procesa en paralelo.

## Formato

`formstool/plsql_format.py` reescribe cada `.sql` con un formato fijo para que el
mismo código, escrito con distinto formato, quede idéntico:

- sangría de 2 espacios por bloque, un parámetro por línea, columnas alineadas
- palabras clave en MAYÚSCULAS; cada identificador con la escritura más usada en
  las carpetas comparadas (así `CLIENTES` y `clientes` no salen como diferencia)
- sin líneas en blanco; textos y comentarios intactos

Nunca cambia el código: si la secuencia de tokens del resultado no es idéntica a la
original, el archivo se copia sin formatear y se informa el error.

## Configuración (variables de entorno)

| Variable     | Por defecto                                          |
|--------------|------------------------------------------------------|
| `FORMS_JAVA` | `C:\Program Files\Java\jdk1.8.0_202\bin\java.exe`; si no existe, el `java` del PATH |
| `FORMS_JAR`  | `..\dist\OracleFormsPLSQLExtractor.jar`              |
| `WINMERGE`   | `C:\Program Files\WinMerge\WinMergeU.exe`            |

FormsPilot inicia Java con `-Djavax.accessibility.assistive_technologies=` para evitar
que proveedores de accesibilidad configurados en el JDK e inexistentes en el equipo
impidan abrir sus ventanas. Al ejecutar el jar directamente, agrega esa opción antes
de `-jar`.

La carpeta de trabajo de `comparar` se cambia con `--base` (por defecto
`C:\temp\PLSQL_BLOCK_TEXT`).

## Pruebas

```
python -m unittest discover -s tests -t .
```

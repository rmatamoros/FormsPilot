# Referencia de comandos

Los ejemplos usan `formstool`, que pasa estos comandos tal cual al jar. Es lo mismo que
`java -jar OracleFormsPLSQLExtractor.jar <comando> ...`. Los comandos propios de `formstool`
(`comparar`, `extraer`, `formatear`) están en [python/README.md](../python/README.md).

| Comando | `.fmb` | `.pll` | Modifica el módulo |
|---------|:------:|:------:|:------------------:|
| `list`, `read` | sí | sí | no |
| `dependencias` | sí | sí | no |
| `write`, `create` | sí | sí | sí |
| `apply` | sí | sí (sin triggers) | sí |
| `list-triggers`, `read-trigger` | sí | no | no |
| `write-trigger`, `create-trigger` | sí | no | sí |
| `list-alerts`, `read-alert` | sí | no | no |
| `write-alert`, `create-alert` | sí | no | sí |
| `read-props` | sí | no | no |
| `write-props`, `inherit-props` | sí | no | sí |
| `deploy` | sí | sí | no (también acepta `.mmb`) |

Los menús (`.mmb`) y las librerías de objetos (`.olb`) **solo se pueden leer**: con `list`, `read` y la
[extracción completa](#extracción-completa). `dependencias` acepta también `.mmb`.

Códigos de salida: `0` éxito, `1` error, `2` uso incorrecto. Los datos salen por la salida
estándar en UTF-8; los mensajes y errores, por la salida de error.

## Program units

```
formstool list   libreria.pll
formstool read   libreria.pll MI_PAQUETE:BODY cuerpo.sql
formstool write  libreria.pll MI_PAQUETE cuerpo.sql
formstool create libreria.pll NUEVA_FUNCION nueva.sql
```

- `list` muestra nombre y tipo, separados por un tabulador.
- `read` devuelve el texto sin formatear. Sin archivo de salida, lo escribe en la consola.
- En `read`, el tipo (`PROCEDURE`, `FUNCTION`, `SPEC` o `BODY`) solo hace falta cuando un paquete
  tiene spec y body con el mismo nombre.
- En `write` y `create` el tipo se deduce del código, que debe empezar con `PROCEDURE`,
  `FUNCTION`, `PACKAGE` o `PACKAGE BODY` (puede haber comentarios antes). El nombre declarado
  debe coincidir con el indicado.
- `write` exige que el program unit exista; `create`, que no exista.

Los archivos de código se leen en UTF-8.

## Menús y librerías de objetos

```
formstool list menu.mmb
formstool read menu.mmb PRINCIPAL.SALIR
formstool list clases.olb
formstool read clases.olb GRUPO_BARRA.KEY-EXIT salida.sql
```

- `list` muestra todo el código, con su nombre completo y su tipo: `PROCEDURE`, `FUNCTION`, `SPEC`, `BODY`,
  `TRIGGER`, `MENUITEM` (código de un item de menú) o `STARTUP` (código de inicio del menú).
- En `read` use el nombre completo que muestra `list`: `MENÚ.ITEM` en un menú y `GRUPO.OBJETO` en una
  librería de objetos. Si dos códigos se llaman igual, agregue el tipo, por ejemplo `AYUDA:TRIGGER`.
- En una librería de objetos se incluye el código de los objetos que están dentro de los grupos.

## Dependencias

```
formstool dependencias forma.fmb
```

Muestra las librerías adjuntas (`LIBRERIA`) y los módulos de los que hereda la forma (`HERENCIA`), con
la ruta donde se encontró cada uno o `NO ENCONTRADO`. Las columnas van separadas por un tabulador.

- Busca en la carpeta actual y en `FORMS_PATH`, del entorno o del registro de Windows.
- `[junto al módulo, fuera de FORMS_PATH]` indica que el archivo existe, pero que Forms puede no
  encontrarlo si se trabaja desde otra carpeta.
- Solo muestra las dependencias directas. Para ver las de una librería, ejecútelo sobre ella.
- Termina con `1` si falta alguna o si no se pudo consultar todo.

## Triggers

La ruta del trigger indica a quién pertenece:

| Ruta                  | Dueño    |
|-----------------------|----------|
| `TRIGGER`             | la forma |
| `BLOQUE.TRIGGER`      | un bloque |
| `BLOQUE.ITEM.TRIGGER` | un item  |

```
formstool list-triggers  forma.fmb
formstool read-trigger   forma.fmb CLIENTES.WHEN-VALIDATE-RECORD validar.sql
formstool write-trigger  forma.fmb CLIENTES.WHEN-VALIDATE-RECORD validar.sql
formstool create-trigger forma.fmb CLIENTES.CODIGO.WHEN-VALIDATE-ITEM codigo.sql
```

Si el trigger hereda su código de otro objeto, `write-trigger` avisa y el código deja de
heredarse.

## Varios cambios a la vez

`apply` recibe grupos de tres argumentos: operación, objetivo y archivo. La operación puede ser
`write`, `create`, `write-trigger` o `create-trigger`.

```
formstool apply forma.fmb write CALCULA_TOTAL total.sql create-trigger WHEN-NEW-FORM-INSTANCE inicio.sql
```

Aplica todos los cambios, compila una vez y guarda una vez. Si algo falla antes de guardar, no se
guarda ninguno. Úselo cuando los cambios dependen entre sí y por separado no compilarían.

## Alertas

```
formstool list-alerts  forma.fmb
formstool read-alert   forma.fmb AL_CONFIRMA
formstool write-alert  forma.fmb AL_CONFIRMA "Title=Confirmar" "AlertMessage=¿Desea continuar?"
formstool create-alert forma.fmb AL_BORRAR CopyFrom=AL_CONFIRMA "AlertMessage=¿Borrar el registro?"
```

Propiedades que se pueden modificar: `Title`, `AlertMessage`, `AlertStyle`, `Button1Label`,
`Button2Label`, `Button3Label`, `DefaultAlertButton`, `Comment`, `VisualAttributeName`,
`ForegroundColor`, `BackColor`, `FillPattern`, `FontName`, `FontSize`, `FontWeight`, `FontStyle`
y `FontSpacing`.

- Un salto de línea dentro de un valor se escribe `\n`.
- `FontSize` va en puntos, igual que en Forms Builder.
- Si un valor de lista no es válido, el error muestra los valores posibles.
- Estos comandos guardan sin compilar, porque una alerta no tiene PL/SQL.

## Propiedades de bloques, items, ventanas y canvas

```
formstool read-props  forma.fmb item CLIENTES.CODIGO
formstool read-props  forma.fmb item CLIENTES.CODIGO Required Prompt
formstool write-props forma.fmb item CLIENTES.CODIGO "Required=true" "Prompt=Código"
formstool read-props  forma.fmb window PRINCIPAL
formstool inherit-props forma.fmb item CLIENTES.CODIGO Width Prompt
```

La clase es `block`, `item`, `window` o `canvas`. Un item se indica como `BLOQUE.ITEM`.

- Sin propiedades, `read-props` muestra todas las que se pueden leer. Los nombres son los de JDAPI,
  no los de la paleta de Forms Builder: consúltelos ahí antes de escribir.
- `[solo lectura]` indica que no se puede modificar y `[heredada]`, que el valor viene de otro objeto.
  Al modificar una propiedad heredada, queda sobrescrita en la forma.
- `inherit-props` hace lo contrario: descarta el valor propio y vuelve al del objeto del que hereda.
  Si la propiedad no queda heredada, el comando aborta y no guarda la forma.
- No se pueden cambiar el nombre del objeto, porque el PL/SQL que lo usa dejaría de funcionar, ni el
  objeto del que hereda.
- Los números se muestran y se escriben como los guarda Forms, que puede usar otra escala que Forms
  Builder. Tome como referencia el valor actual. `FontSize` es la excepción: va en puntos.
- Un salto de línea dentro de un valor se escribe `\n`.
- Se guardan todas las propiedades indicadas o ninguna. Al final se muestra el valor anterior y el
  nuevo de cada una.
- `write-props` e `inherit-props` guardan **sin compilar**. Algunos cambios, como el tipo de dato de un item, pueden
  afectar al PL/SQL: compile la forma después.

## Qué pasa al escribir código

1. Si falta una librería adjunta o un objeto subclasificado, se aborta: guardar así dañaría esas
   referencias.
2. Se compila todo el PL/SQL del módulo. Si no compila, no se guarda.
3. Se escribe en una carpeta temporal (`.pu_tmp_*`, junto al módulo) y luego se reemplaza el
   original.

Las formas se vuelven a abrir para confirmar que cada cambio quedó guardado. Las librerías se
regeneran con `frmcmp` y se comparan con lo esperado antes de reemplazar el original.

La herramienta **no crea una copia de respaldo** del módulo local ni genera el `.fmx` o `.plx`:
use control de versiones y `deploy` o Forms para generar el ejecutable.

### Conexión a la base de datos

Para compilar se usa `FORMS_USERID` (`usuario/clave@base`). Si no está definida, se piden los
datos por consola o en una ventana. La clave no se guarda; el usuario y la base se recuerdan. Si
se cancela, compila sin conexión, y fallará el código que use tablas o paquetes de la base.

## `deploy`

```
formstool deploy forma.fmb
formstool deploy forma.fmb /apps/forms/ventas /apps/forms/compras
```

Sin carpetas, busca dónde está hoy el ejecutable y pregunta una por una. Con carpetas, despliega
en todas **sin preguntar**. Si la compilación falla, no toca ningún destino. Antes de reemplazar
un ejecutable guarda copia en `respaldo/<fecha>/`, dentro de la carpeta de compilación. En
librerías también copia el `.pll`.

La preparación del servidor está en el [README](../README.md#preparar-el-servidor-para-deploy).

## Extracción completa

Sin comando, el jar extrae todos los `.fmb`, `.pll`, `.mmb` y `.olb` de la carpeta actual. Equivale a
`formstool extraer <carpeta>`.

> **Cuidado:** por cada módulo se usa una carpeta con su mismo nombre (`forma.fmb` → `forma\`) y
> **se borra todo su contenido** antes de extraer. No guarde nada ahí. En menús y librerías de objetos la
> carpeta lleva el tipo: `menu.mmb` → `menu_mmb\` y `clases.olb` → `clases_olb\`.

Código PL/SQL, ya formateado para comparar:

| Archivo                             | Contenido            |
|-------------------------------------|----------------------|
| `<PROGRAM_UNIT>.sql`                | procedimiento o función |
| `<PAQUETE>.SPEC.sql`, `<PAQUETE>.BODY.sql` | spec y body de un paquete |
| `TRIGGER_<TRIGGER>.sql`             | trigger de la forma  |
| `<BLOQUE>_TRIGGER_<TRIGGER>.sql`    | trigger de un bloque |
| `<BLOQUE>-<ITEM>_TRIGGER_<TRIGGER>.sql` | trigger de un item |
| `<CLASE>.PropertyClass_TRIGGER_<TRIGGER>.sql` | trigger de una clase de propiedades |
| `<EVENTO>.Event_TRIGGER_<TRIGGER>.sql` | trigger de un evento |
| `<MENÚ>-<ITEM>.MenuItem.sql` | código de un item de menú |

Módulo completo, con propiedades y código sin formatear: `<módulo>.xml`.

Propiedades, una por línea:

| Extensión | Objeto | Extensión | Objeto |
|-----------|--------|-----------|--------|
| `.frmprops` | la forma | `.pllprops` | la librería |
| `.bl` | bloque | `.it` | item |
| `.tr` | trigger de la forma | `.bltr` | trigger de bloque |
| `.pu` | program unit | `.al` | alerta |
| `.lib` | librería adjunta | `.can` | canvas |
| `.lov` | lista de valores | `.grp` | record group |
| `.win` | ventana | `.va` | atributo visual |
| `.pcl` | clase de propiedades | `.obj` | grupo de objetos |
| `.par` | parámetro | `.menu` | menú |

Los triggers de item usan `.ittr`. En los paquetes, el tipo también va en el nombre:
`<PAQUETE>.SPEC.pu` y `<PAQUETE>.BODY.pu`.

Los demás objetos van juntos en un archivo por objeto padre y clase,
`<PADRE>.<clase del padre>.<clase>.props`, con una sección `[NOMBRE]` para cada uno.
Su código, si tiene, va en los `.sql` ya descritos:

| Ejemplo | Contenido |
|---------|-----------|
| `CLIENTES.Block.Relation.props` | relaciones del bloque `CLIENTES` |
| `CLIENTES-ESTADO.Item.RadioButton.props` | radio buttons del item `CLIENTES.ESTADO` |
| `CV_DATOS.Canvas.TabPage.props`, `CV_DATOS.Canvas.Graphics.props` | pestañas y gráficos del canvas |
| `LV_PAIS.LOV.LOVColumnMapping.props` | columnas de la lista de valores |
| `RG_PAIS.RecordGroup.RecordGroupColumn.props` | columnas del record group |
| `FORMA.FormModule.Editor.props` | editores de la forma |

Lo mismo se aplica a orígenes de datos de bloques, items de menú, eventos, reportes, contenido de
grupos de objetos y librerías adjuntas de un `.pll`. Si JDAPI no permite leer alguna de estas listas,
el log lo avisa y la extracción sigue.

Si una carpeta se extrajo con una versión anterior, le faltan estos archivos: vuelva a extraer ambas
antes de comparar.

Las versiones anteriores escribían spec y body en un solo `<PAQUETE>.sql`. Si tiene carpetas
extraídas con ellas, vuelva a extraer ambas antes de comparar.

### Menús y librerías de objetos

| Archivo | Contenido |
|---------|-----------|
| `<NOMBRE COMPLETO>.<TIPO>.sql` | cada código que muestra `list`, por ejemplo `PRINCIPAL.SALIR.MENUITEM.sql` |
| `<MENÚ>.MenuModule.<clase>.props` | menús con sus items, program units y librerías adjuntas de un `.mmb` |
| `<OBJETO>.<clase>.props` | cada objeto de un `.olb`, con lo que contiene |
| `<LIBRERÍA>.ObjectLibrary.ObjectLibraryTab.props` | pestañas de un `.olb` y los objetos de cada una |
| `<MÓDULO>.mmbprops`, `<MÓDULO>.olbprops` | propiedades del módulo |
| `<módulo>.xml` | módulo completo |

### Errores

Si algo falla en un módulo, el error se escribe en el log y la extracción sigue con los demás. Al
final termina con código `1`, y `comparar` se detiene sin formatear ni comparar. Para comparar de
todos modos lo que se haya extraído, use `formstool comparar --sin-extraer`. Tenga en
cuenta que un módulo que no se pudo abrir conserva los archivos de la extracción anterior.

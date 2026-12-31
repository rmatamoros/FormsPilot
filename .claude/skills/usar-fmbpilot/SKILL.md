---
name: usar-fmbpilot
description: Use when someone wants to read, search, extract, change, compare or deploy the PL/SQL, triggers, program units, alerts or object properties of an Oracle Forms module (.fmb, .pll, .mmb) with fmbPilot or formstool, or when one of those commands fails. También para "extraer la forma", "modificar un trigger", "cambiar una propiedad", "comparar DEV y PROD", "desplegar" o "compilar en el servidor". Para instalar o recompilar la herramienta use instalar-fmbpilot.
---

# Usar fmbPilot

`formstool` lee y escribe módulos de Oracle Forms sin abrir Forms Builder. Requiere Windows con Forms
instalado. Responda en el idioma de la persona.

Los ejemplos escriben `formstool`; si no está en el `PATH`, use la ruta de `python\formstool.bat` de
este repositorio. Si el programa no arranca, siga el skill `instalar-fmbpilot`.

La sintaxis completa está en [docs/comandos.md](../../../docs/comandos.md) y, para `comparar`,
`extraer` y `formatear`, en [python/README.md](../../../python/README.md). Consúltelas antes de usar
un comando que no aparezca aquí.

## Elegir el comando

| Se quiere | Comando | Qué cambia |
|-----------|---------|------------|
| Ver qué contiene un módulo | `list`, `list-triggers`, `list-alerts` | nada |
| Leer un objeto | `read`, `read-trigger`, `read-alert` | nada en el módulo |
| Ver propiedades de un bloque, item, ventana o canvas | `read-props` | nada |
| Cambiar esas propiedades | `write-props` | el módulo |
| Devolverlas a su valor heredado | `inherit-props` | el módulo |
| Saber qué librerías o módulos faltan | `dependencias` | nada |
| Buscar en todo el código | `extraer <carpeta>` y buscar en los `.sql` | borra y recrea una carpeta por módulo |
| Cambiar un objeto existente | `write`, `write-trigger`, `write-alert` | el módulo |
| Agregar un objeto | `create`, `create-trigger`, `create-alert` | el módulo |
| Varios cambios de código que dependen entre sí | `apply` | el módulo, todo o nada |
| Comparar dos versiones | `comparar` | carpetas extraídas y `_FMT` |
| Compilar en el servidor y publicar | `deploy` | el servidor |

Los triggers, las alertas y `read-props`, `write-props` e `inherit-props` son solo para `.fmb`. Un `.mmb` solo admite `deploy`.

## Modificar código

1. **Respalde.** La herramienta no guarda copia del módulo. Confirme que está en control de versiones
   sin cambios pendientes, o cópielo a otra carpeta.
2. **Lea el objeto a un archivo**, indicando el archivo de salida en lugar de redirigir con `>`, que en
   PowerShell puede cambiar la codificación:
   ```bat
   formstool read forma.fmb MI_PAQUETE:BODY cuerpo.sql
   ```
   Parta siempre de `read` o `read-trigger`. Los `.sql` de una extracción están reformateados: sirven
   para buscar y comparar, no para escribirlos de vuelta.
3. **Edite solo lo necesario** y guarde en UTF-8. Muestre el cambio a la persona.
4. **Escriba.** El nombre va sin tipo, porque se deduce del código:
   ```bat
   formstool write forma.fmb MI_PAQUETE cuerpo.sql
   ```
   Si varios cambios no compilan por separado, use un solo `apply`.
5. **Compruebe** que el código de salida sea `0` y vuelva a leer el objeto.
6. **Informe** qué cambió, si hubo avisos y que falta generar el `.fmx` o `.plx`. `write` no lo genera.

Se compila el módulo entero antes de guardar. Un error puede venir de otro objeto que ya estaba mal:
compárelo con lo que cambió antes de corregir nada más, y no amplíe el cambio sin preguntar.

### Propiedades

Respalde igual que con el código. Ejecute `read-props` primero para conocer el nombre exacto, el valor
actual y su escala: los números no siempre coinciden con los de Forms Builder.

```bat
formstool read-props  forma.fmb item CLIENTES.CODIGO
formstool write-props forma.fmb item CLIENTES.CODIGO "Required=true" "Prompt=Código"
```

`inherit-props` recibe solo nombres (`inherit-props forma.fmb item CLIENTES.CODIGO Width`) y descarta el
valor propio: muestre antes a la persona el valor actual. Si avisa que no quedó como heredada, dígaselo.

`write-props` e `inherit-props` guardan sin compilar: diga que falta compilar la forma. Si la propiedad está `[heredada]`,
pregunte antes si el cambio va en el objeto original. Otros objetos, como LOV o record groups, solo se
pueden leer con `extraer`.

### Menús y librerías de objetos

Los `.mmb` y `.olb` solo se leen, con `list`, `read` y `extraer`. En `read` use el nombre completo que muestra
`list` (`PRINCIPAL.SALIR`, `GRUPO.OBJETO`). Para modificarlos hace falta Forms Builder: dígalo.

### Conexión al compilar

Sin `FORMS_USERID`, los comandos que compilan piden usuario y clave. Si usted ejecuta el comando no hay
consola, así que **se abre una ventana en el equipo de la persona** y el comando espera. Avísele antes.
Si la cancela, se compila sin conexión y falla el código que use tablas o paquetes de la base.

## Extraer y comparar

- `extraer` procesa todos los `.fmb`, `.pll`, `.mmb` y `.olb` de la carpeta y **borra** la carpeta de cada
  módulo (`forma.fmb` → `forma\`, `menu.mmb` → `menu_mmb\`, `clases.olb` → `clases_olb\`). Revise antes si existen y qué contienen. Ante la duda, copie los
  módulos a una carpeta nueva y extraiga ahí.
- `comparar` espera los módulos en `DEV` y `PROD` dentro de `C:\temp\PLSQL_BLOCK_TEXT`; se cambia con
  otros nombres o con `--base`. También borra y recrea `<carpeta>_FMT`.
- `formatear ORIGEN DESTINO` **borra DESTINO** antes de escribir. Deben ser carpetas distintas.
- Para analizar usted las diferencias, use `comparar --sin-winmerge` y compare las dos carpetas `_FMT`.
- Si termina con código `1`, lea `<carpeta>_extraccion.log`. Un módulo que no se pudo abrir conserva los
  archivos de la extracción anterior: no presente esos datos como actuales.

## Desplegar

`deploy` sube el archivo local, lo compila en el servidor y reemplaza el ejecutable. Al indicar carpetas
**no pregunta nada**.

1. Muestre a la persona el módulo, el sitio (`FORMS_DEPLOY_SITE`) y cada carpeta destino.
2. Espere un sí explícito para ese despliegue. Haber pedido un cambio de código no autoriza a desplegarlo,
   y un sí anterior no sirve para otro módulo ni para otra carpeta.
3. Ejecute `formstool deploy forma.fmb /ruta/destino`. Sin carpetas, busca dónde está hoy el ejecutable y
   abre una ventana para que la persona elija.
4. Informe a qué carpetas llegó y dónde quedó el respaldo, que muestra el propio comando. Puede fallar una
   carpeta y haberse copiado en las demás.

## Errores

| Mensaje | Qué hacer |
|---------|-----------|
| `no pudo cargar la biblioteca nativa de Forms (frmjapi)` | Siga el skill `instalar-fmbpilot`: falta `<ORACLE_HOME>\bin` en el `PATH`, o Java y Forms no son de los mismos bits |
| `Hay 2 program units llamados X` | Agregue el tipo en `read`: `X:SPEC` o `X:BODY` |
| `El código declara X pero el program unit indicado es Y` | Deben coincidir; en `write` el nombre va sin `:BODY` |
| `No existe` / `Ya existe` | `write` es para lo que existe y `create` para lo nuevo. Confirme el nombre con `list` o `list-triggers` |
| `No se pudo abrir ... FORMS_PATH` | Falta una librería adjunta o una forma de referencia. Ejecute `dependencias` para ver cuál y agregue su carpeta a `FORMS_PATH` |
| `La compilación falló; ... NO se modificó` | Lea el detalle. Si faltan tablas o paquetes, revise si compiló sin conexión |
| `No se pudo conectar a la base de datos` | La persona revisa `FORMS_USERID` o los datos que escribió |
| `La librería regenerada no coincide con lo esperado` | Error de sintaxis, o texto después del `END` final, que un `.pll` no conserva |
| `El código tiene caracteres que no existen en ...` | En `.pll` solo se admiten caracteres de la codificación de Windows; cambie los demás |
| `No se pudo ejecutar frmcmp` | Agregue `<ORACLE_HOME>\bin` al `PATH`; hace falta para modificar `.pll` |
| `AVISO: ... hereda de otro objeto` | El código dejó de heredarse. Dígaselo a la persona: quizá el cambio iba en el objeto original |
| `El despliegue se detuvo en el servidor antes de copiar` | Ningún destino cambió. Lea el error de compilación que sigue |

## Reglas

- **Claves:** no pida la de la base ni la del servidor en el chat, ni muestre el valor de `FORMS_USERID`.
  La persona la define en su equipo o la escribe en la ventana.
- **Un comando a la vez por módulo**, y con el módulo cerrado en Forms Builder: si queda abierto ahí,
  guardarlo después puede sobrescribir el cambio.
- **Código `0` no es una prueba funcional:** significa que compiló y se guardó. Diga qué falta probar en
  la aplicación.

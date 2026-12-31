package oracleformsplsqlextractor;

import java.io.File;
import java.io.FileDescriptor;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import oracle.forms.jdapi.Alert;
import oracle.forms.jdapi.AttachedLibrary;
import oracle.forms.jdapi.JdapiMetaProperty;
import oracle.forms.jdapi.Block;
import oracle.forms.jdapi.FormModule;
import oracle.forms.jdapi.Item;
import oracle.forms.jdapi.JdapiObject;
import oracle.forms.jdapi.Trigger;
import oracle.forms.jdapi.Jdapi;
import oracle.forms.jdapi.JdapiException;
import oracle.forms.jdapi.JdapiIterator;
import oracle.forms.jdapi.JdapiModule;
import oracle.forms.jdapi.JdapiTypes;
import oracle.forms.jdapi.MenuModule;
import oracle.forms.jdapi.ObjectLibrary;
import oracle.forms.jdapi.PlsqlModule;
import oracle.forms.jdapi.ProgramUnit;

/**
 * Comandos para trabajar con un program unit puntual de una forma (.fmb) o librería (.pll):
 *
 * <pre>
 *   list   &lt;módulo&gt;                      lista nombre y tipo de cada program unit
 *   read   &lt;módulo&gt; &lt;PU[:TIPO]&gt; [archivo]  devuelve el texto crudo (stdout o archivo, UTF-8)
 *   write  &lt;módulo&gt; &lt;PU&gt; &lt;archivo.sql&gt;     reemplaza el texto, compila y guarda
 *   create &lt;módulo&gt; &lt;PU&gt; &lt;archivo.sql&gt;     crea el program unit, compila y guarda
 * </pre>
 *
 * y los equivalentes para triggers de formas (list-triggers, read-trigger, write-trigger,
 * create-trigger), donde el trigger se indica como TRIGGER, BLOQUE.TRIGGER o BLOQUE.ITEM.TRIGGER.
 *
 * Reglas de escritura (write/create):
 * <ul>
 *   <li>Si una librería adjunta o una subclase no se resuelve al abrir, se aborta.</li>
 *   <li>Se compila todo el PL/SQL del módulo; si falla, NO se guarda.</li>
 *   <li>Formas .fmb: se modifican y guardan con JDAPI.</li>
 *   <li>Librerías .pll: JDAPI no puede guardarlas, así que se regeneran con frmcmp
 *       (debe estar en el PATH) a partir de un .pld armado con el texto de todos los
 *       program units, y se comprueba que nada más haya cambiado.</li>
 *   <li>La credencial de base de datos se toma de la variable de entorno FORMS_USERID
 *       (usuario/clave@base). Sin ella se piden los datos por consola o, si no hay consola,
 *       en una ventana; si la persona cancela se compila sin conexión.</li>
 *   <li>Se guarda primero en una carpeta temporal y luego se reemplaza el original,
 *       para no dejar el módulo a medio escribir si algo falla.</li>
 * </ul>
 */
final class ProgramUnitTool {

    private static final Logger LOG = Logger.getLogger(ProgramUnitTool.class.getName());

    static final String ENV_USERID = "FORMS_USERID";

    private static final String USO = String.join(System.lineSeparator(),
            "Uso:",
            "  list   <módulo>                        lista los program units (nombre y tipo); en .mmb y .olb,",
            "                                         todo el código: también triggers e items de menú",
            "  read   <módulo> <PU[:TIPO]> [archivo]  texto crudo del program unit; en .mmb y .olb, <PU> es el",
            "                                         nombre que muestra list, p. ej. MENU.ITEM o GRUPO.OBJETO",
            "  write  <módulo> <PU> <archivo.sql>     reemplaza el texto, compila y guarda",
            "  create <módulo> <PU> <archivo.sql>     crea el program unit, compila y guarda",
            "  dependencias <módulo>                  librerías adjuntas y módulos de los que hereda, y dónde están",
            "",
            "  list-triggers  <forma>                         lista los triggers de la forma",
            "  read-trigger   <forma> <ruta> [archivo]        texto crudo del trigger",
            "  write-trigger  <forma> <ruta> <archivo.sql>    reemplaza el texto, compila y guarda",
            "  create-trigger <forma> <ruta> <archivo.sql>    crea el trigger, compila y guarda",
            "",
            "  <ruta>    TRIGGER (de la forma), BLOQUE.TRIGGER o BLOQUE.ITEM.TRIGGER",
            "",
            "  apply <módulo> <op> <objetivo> <archivo.sql> [<op> <objetivo> <archivo.sql> ...]",
            "                                                 varios cambios de código en una sola operación:",
            "                                                 se aplican todos, se compila una vez y se guarda",
            "                                                 una vez; si algo falla no se guarda ninguno",
            "            <op> es write, create, write-trigger o create-trigger",
            "",
            "  list-alerts <forma>                            lista las alertas (nombre, estilo, mensaje)",
            "  read-alert  <forma> <alerta>                   propiedades de la alerta",
            "  write-alert <forma> <alerta> Prop=valor ...    modifica propiedades y guarda (no compila)",
            "  create-alert <forma> <alerta> [CopyFrom=OTRA] [Prop=valor ...]",
            "                                                 crea la alerta, vacía o como copia de otra",
            "",
            "  Prop      Title, AlertMessage, AlertStyle, Button1Label, Button2Label, Button3Label,",
            "            DefaultAlertButton, Comment, VisualAttributeName, ForegroundColor, BackColor,",
            "            FillPattern, FontName, FontSize, FontWeight, FontStyle, FontSpacing",
            "            (un salto de línea dentro del valor se escribe \\n)",
            "",
            "  read-props  <forma> <clase> <objeto> [Prop ...]       propiedades del objeto (todas o las indicadas)",
            "  write-props <forma> <clase> <objeto> Prop=valor ...   modifica propiedades y guarda (no compila)",
            "  inherit-props <forma> <clase> <objeto> Prop ...       devuelve las propiedades a su valor heredado y guarda",
            "            <clase> es block, item, window o canvas; un item se indica como BLOQUE.ITEM",
            "",
            "  deploy <módulo> [carpeta_destino ...]          sube el .fmb/.pll/.mmb al servidor, lo compila allá y,",
            "                                                 si compiló, copia el ejecutable a las carpetas destino;",
            "                                                 sin carpetas, busca dónde está hoy el ejecutable y",
            "                                                 pregunta carpeta por carpeta (s/n) si se despliega ahí",
            "            requiere FORMS_DEPLOY_SITE (sitio guardado de WinSCP) y FORMS_DEPLOY_DIR",
            "            (carpeta de compilación del servidor, con compilaf.sh, compilal.sh y compilam.sh)",
            "  <módulo>  archivo .fmb o .pll (escribir en .pll requiere frmcmp en el PATH)",
            "            list y read también aceptan menús .mmb y librerías de objetos .olb, solo para lectura;",
            "            dependencias acepta .mmb",
            "  TIPO      PROCEDURE, FUNCTION, SPEC o BODY; solo hace falta en read cuando",
            "            un paquete tiene spec y body con el mismo nombre (en .mmb y .olb también",
            "            TRIGGER, MENUITEM o STARTUP)",
            "  " + ENV_USERID + "  variable de entorno usuario/clave@base para compilar con base de datos;",
            "            si no está definida, write/create piden los datos (consola o ventana)",
            "",
            "Sin argumentos: extrae todos los .fmb, .pll, .mmb y .olb de la carpeta actual.");

    /** Primera palabra clave y nombre con que empieza el texto de un program unit. */
    private static final Pattern ENCABEZADO = Pattern.compile(
            "^(PROCEDURE|FUNCTION|PACKAGE\\s+BODY|PACKAGE)\\s+(\"[^\"]+\"|[A-Za-z][\\w$#]*)",
            Pattern.CASE_INSENSITIVE);

    private ProgramUnitTool() {
    }

    /** Error esperado: se muestra el mensaje sin stacktrace. */
    private static final class ToolException extends Exception {
        ToolException(String message) {
            super(message);
        }
    }

    /** Ejecuta un comando. Devuelve el código de salida: 0 éxito, 1 error, 2 uso incorrecto. */
    static int run(String[] args) {
        String comando = args[0].toLowerCase(Locale.ROOT);
        // Mensajes en UTF-8, igual que la salida de read/list, para que quien invoca los lea bien.
        try {
            System.setErr(new PrintStream(new FileOutputStream(FileDescriptor.err), true, "UTF-8"));
        } catch (java.io.UnsupportedEncodingException ex) {
            // se queda la codificación por defecto
        }
        try {
            switch (comando) {
                case "list":
                    if (args.length != 2) return uso();
                    list(args[1]);
                    return 0;
                case "dependencias":
                    if (args.length != 2) return uso();
                    return dependencias(args[1]);
                case "read":
                    if (args.length != 3 && args.length != 4) return uso();
                    read(args[1], args[2], args.length == 4 ? Paths.get(args[3]) : null);
                    return 0;
                case "write":
                    if (args.length != 4) return uso();
                    write(args[1], args[2], Paths.get(args[3]), false);
                    return 0;
                case "create":
                    if (args.length != 4) return uso();
                    write(args[1], args[2], Paths.get(args[3]), true);
                    return 0;
                case "apply":
                    if (args.length < 5) return uso();
                    apply(args[1], java.util.Arrays.asList(args).subList(2, args.length));
                    return 0;
                case "deploy":
                    return DeployTool.run(args);
                case "list-alerts":
                    if (args.length != 2) return uso();
                    listAlerts(args[1]);
                    return 0;
                case "read-alert":
                    if (args.length != 3) return uso();
                    readAlert(args[1], args[2]);
                    return 0;
                case "write-alert":
                    if (args.length < 4) return uso();
                    writeAlert(args[1], args[2], java.util.Arrays.asList(args).subList(3, args.length), false);
                    return 0;
                case "create-alert":
                    if (args.length < 3) return uso();
                    writeAlert(args[1], args[2], java.util.Arrays.asList(args).subList(3, args.length), true);
                    return 0;
                case "read-props":
                    if (args.length < 4) return uso();
                    readProps(args[1], args[2], args[3], java.util.Arrays.asList(args).subList(4, args.length));
                    return 0;
                case "write-props":
                    if (args.length < 5) return uso();
                    writeProps(args[1], args[2], args[3], java.util.Arrays.asList(args).subList(4, args.length));
                    return 0;
                case "inherit-props":
                    if (args.length < 5) return uso();
                    inheritProps(args[1], args[2], args[3], java.util.Arrays.asList(args).subList(4, args.length));
                    return 0;
                case "list-triggers":
                    if (args.length != 2) return uso();
                    listTriggers(args[1]);
                    return 0;
                case "read-trigger":
                    if (args.length != 3 && args.length != 4) return uso();
                    readTrigger(args[1], args[2], args.length == 4 ? Paths.get(args[3]) : null);
                    return 0;
                case "write-trigger":
                    if (args.length != 4) return uso();
                    writeTrigger(args[1], args[2], Paths.get(args[3]), false);
                    return 0;
                case "create-trigger":
                    if (args.length != 4) return uso();
                    writeTrigger(args[1], args[2], Paths.get(args[3]), true);
                    return 0;
                default:
                    return uso();
            }
        } catch (ToolException ex) {
            System.err.println("ERROR: " + ex.getMessage());
            return 1;
        } catch (Exception ex) {
            LOG.log(Level.SEVERE, "Error inesperado en el comando " + comando, ex);
            return 1;
        }
    }

    private static int uso() {
        System.err.println(USO);
        return 2;
    }

    // ---------------------- Comandos -------------------------

    private static void list(String modulo) throws ToolException {
        Path ruta = rutaLectura(modulo, ".fmb", ".pll", ".mmb", ".olb");
        JdapiModule m = abrir(ruta);
        try {
            PrintStream out = salidaUtf8();
            if (esSoloLectura(ruta)) {
                for (ModuleCode.Pieza p : piezas(m)) {
                    out.println(p.ruta + "\t" + p.tipo);
                }
                out.flush();
                return;
            }
            for (ProgramUnit pu : programUnits(m)) {
                out.println(pu.getName() + "\t" + nombreTipo(pu.getProgramUnitType()));
            }
            out.flush();
        } finally {
            destruir(m);
        }
    }

    /**
     * Muestra las librerías adjuntas y los módulos de los que hereda (subclasificación), con la ruta
     * donde se encontró cada uno. Devuelve 1 si falta alguno o si no se pudo consultar todo.
     */
    private static int dependencias(String modulo) throws ToolException {
        Path ruta = rutaLectura(modulo, ".fmb", ".pll", ".mmb");
        // Que falte una dependencia no debe impedir abrir el módulo: es justo lo que se quiere averiguar.
        Jdapi.setFailLibraryLoad(false);
        Jdapi.setFailSubclassLoad(false);

        String formsPath = System.getenv("FORMS_PATH");
        if (formsPath == null || formsPath.trim().isEmpty()) {
            formsPath = formsPathDelRegistro();
        }
        if (formsPath.isEmpty()) {
            System.err.println("AVISO: FORMS_PATH no está definido en el entorno ni en el registro de Windows.");
        }
        // Forms busca en la carpeta actual y en FORMS_PATH.
        List<File> carpetas = new ArrayList<>();
        carpetas.add(new File("").getAbsoluteFile());
        for (String c : formsPath.split(File.pathSeparator)) {
            if (!c.trim().isEmpty()) {
                carpetas.add(new File(expandirVariables(c.trim())));
            }
        }

        boolean completo = true;
        Set<String> filas = new LinkedHashSet<>();
        int faltan = 0;
        if (!tieneExtension(ruta, ".pll")) {
            try {
                String[] origenes = Jdapi.getSubclassingDependencies(ruta.toString());
                for (String o : origenes == null ? new String[0] : origenes) {
                    if (o != null && !o.trim().isEmpty()) {
                        filas.add(filaDependencia("HERENCIA", o.trim(), carpetas, ruta, "fmb", "olb", "mmb"));
                    }
                }
            } catch (JdapiException ex) {
                completo = false;
                System.err.println("AVISO: no se pudieron consultar los módulos de los que hereda: " + ex.getMessage());
            }
        }
        try {
            JdapiModule m = abrir(ruta);
            try {
                JdapiIterator it = m instanceof FormModule
                        ? ((FormModule) m).getAttachedLibraries()
                        : m instanceof MenuModule ? ((MenuModule) m).getAttachedLibraries()
                        : ((PlsqlModule) m).getAttachedLibraries();
                while (it != null && it.hasNext()) {
                    AttachedLibrary al = (AttachedLibrary) it.next();
                    String loc = al.getLibraryLocation();
                    filas.add(filaDependencia("LIBRERIA", loc == null || loc.trim().isEmpty() ? al.getName() : loc.trim(),
                            carpetas, ruta, "pll", "plx"));
                }
            } finally {
                destruir(m);
            }
        } catch (ToolException ex) {
            completo = false;
            System.err.println("AVISO: no se pudieron consultar las librerías adjuntas. "
                    + ex.getMessage().replace(AYUDA_DEPENDENCIAS, ""));
        }

        PrintStream out = salidaUtf8();
        for (String fila : filas) {
            out.println(fila);
            if (fila.endsWith(NO_ENCONTRADO)) {
                faltan++;
            }
        }
        out.flush();
        if (faltan > 0) {
            System.err.println("Dependencias de " + ruta.getFileName() + ": faltan " + faltan + " de " + filas.size()
                    + ". Agregue a FORMS_PATH la carpeta que las contiene.");
        } else if (completo) {
            System.err.println(filas.isEmpty() ? ruta.getFileName() + " no tiene dependencias."
                    : "Dependencias de " + ruta.getFileName() + ": encontradas " + filas.size() + " de " + filas.size() + ".");
        }
        return faltan == 0 && completo ? 0 : 1;
    }

    private static final String NO_ENCONTRADO = "NO ENCONTRADO";
    private static final String AYUDA_DEPENDENCIAS = " El comando dependencias muestra cuáles faltan.";

    /** Tipo, nombre y ubicación, separados por tabuladores. */
    private static String filaDependencia(String tipo, String nombre, List<File> carpetas, Path modulo,
            String... extensiones) {
        String prefijo = tipo + "\t" + nombre + "\t";
        List<String> candidatos = new ArrayList<>();
        String extension = nombre.substring(nombre.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        boolean traeExtension = nombre.lastIndexOf('.') > 0 && java.util.Arrays.asList(extensiones).contains(extension);
        if (traeExtension) {
            candidatos.add(nombre);
        }
        for (String e : extensiones) {
            // Una librería puede estar solo compilada (.plx); una forma de referencia necesita su propio archivo.
            if (!traeExtension || extension.equals("pll")) {
                candidatos.add((traeExtension ? nombre.substring(0, nombre.lastIndexOf('.')) : nombre) + "." + e);
            }
        }
        for (String c : candidatos) {
            File directo = new File(c);
            if (directo.isAbsolute() && directo.isFile()) {
                return prefijo + directo;
            }
        }
        for (File carpeta : carpetas) {
            File f = buscarEn(carpeta, candidatos);
            if (f != null) {
                return prefijo + f;
            }
        }
        File junto = buscarEn(modulo.getParent().toFile(), candidatos);
        return prefijo + (junto == null ? NO_ENCONTRADO : junto + "   [junto al módulo, fuera de FORMS_PATH]");
    }

    private static File buscarEn(File carpeta, List<String> candidatos) {
        for (String c : candidatos) {
            File f = new File(carpeta, c.substring(Math.max(c.lastIndexOf('/'), c.lastIndexOf('\\')) + 1));
            if (f.isFile()) {
                return f;
            }
        }
        return null;
    }

    /** Reemplaza %VARIABLE% por su valor en el entorno; si no existe, la deja igual. */
    private static String expandirVariables(String s) {
        Matcher m = Pattern.compile("%([^%]+)%").matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String valor = System.getenv(m.group(1));
            m.appendReplacement(sb, Matcher.quoteReplacement(valor == null ? m.group() : valor));
        }
        return m.appendTail(sb).toString();
    }

    private static void read(String modulo, String puArg, Path destino) throws ToolException, IOException {
        Path ruta = rutaLectura(modulo, ".fmb", ".pll", ".mmb", ".olb");
        if (esSoloLectura(ruta)) {
            readPieza(ruta, puArg, destino);
            return;
        }
        String nombre = puArg;
        Integer tipo = null;
        int sep = puArg.lastIndexOf(':');
        if (sep > 0) {
            nombre = puArg.substring(0, sep);
            tipo = tipoDesdeNombre(puArg.substring(sep + 1));
        }

        JdapiModule m = abrir(ruta);
        try {
            List<ProgramUnit> encontrados = buscar(m, nombre, tipo);
            if (encontrados.isEmpty()) {
                throw new ToolException("No existe el program unit " + puArg + " en " + modulo);
            }
            if (encontrados.size() > 1) {
                throw new ToolException("Hay " + encontrados.size() + " program units llamados " + nombre
                        + " (" + describir(encontrados) + "). Indique el tipo, por ejemplo " + nombre + ":BODY");
            }
            String texto = encontrados.get(0).getProgramUnitText();
            escribirTexto(texto == null ? "" : texto, destino);
        } finally {
            destruir(m);
        }
    }

    /** read en un menú o una librería de objetos: el código se busca por la ruta que muestra list. */
    private static void readPieza(Path ruta, String objetivo, Path destino) throws ToolException, IOException {
        int sep = objetivo.lastIndexOf(':');
        String nombre = sep > 0 ? objetivo.substring(0, sep) : objetivo;
        String tipo = sep > 0 ? objetivo.substring(sep + 1) : null;
        JdapiModule m = abrir(ruta);
        try {
            List<ModuleCode.Pieza> encontradas = new ArrayList<>();
            StringBuilder tipos = new StringBuilder();
            for (ModuleCode.Pieza p : piezas(m)) {
                if (p.ruta.equalsIgnoreCase(nombre) && (tipo == null || p.tipo.equalsIgnoreCase(tipo))) {
                    encontradas.add(p);
                    tipos.append(tipos.length() == 0 ? "" : ", ").append(p.tipo);
                }
            }
            if (encontradas.isEmpty()) {
                throw new ToolException("No existe " + objetivo + " en " + ruta.getFileName()
                        + ". Use el nombre completo que muestra list.");
            }
            if (encontradas.size() > 1) {
                throw new ToolException("Hay " + encontradas.size() + " códigos llamados " + nombre + " (" + tipos
                        + "). " + (tipo == null ? "Indique el tipo, por ejemplo " + nombre + ":" + encontradas.get(0).tipo
                        : "Use extraer para obtenerlos en archivos separados."));
            }
            escribirTexto(encontradas.get(0).texto, destino);
        } finally {
            destruir(m);
        }
    }

    private static void escribirTexto(String texto, Path destino) throws IOException {
        if (destino != null) {
            FileHelper.writeStringToFile(destino, texto);
        } else {
            PrintStream out = salidaUtf8();
            out.print(texto);
            out.flush();
        }
    }

    /** Un cambio pedido: escribir o crear un program unit o un trigger con el código de un archivo. */
    private static final class Cambio {
        final boolean esTrigger;
        final boolean crear;
        final String objetivo;   // nombre del program unit o ruta del trigger, como se indicó
        final String texto;
        final int tipo;          // solo program units
        final String[] partes;   // solo triggers

        Cambio(boolean esTrigger, boolean crear, String objetivo, String texto, int tipo, String[] partes) {
            this.esTrigger = esTrigger;
            this.crear = crear;
            this.objetivo = objetivo;
            this.texto = texto;
            this.tipo = tipo;
            this.partes = partes;
        }

        String clave() {
            return objetivo.toUpperCase(Locale.ROOT) + (esTrigger ? " (trigger)" : " (" + nombreTipo(tipo) + ")");
        }

        String descripcion() {
            return esTrigger ? "el trigger " + objetivo.toUpperCase(Locale.ROOT) : clave();
        }
    }

    private static Cambio cambioPu(String nombrePu, Path fuente, boolean crear) throws ToolException, IOException {
        if (!Files.isRegularFile(fuente)) {
            throw new ToolException("No existe el archivo con el código: " + fuente);
        }
        String texto = leerFuente(fuente);
        Matcher enc = ENCABEZADO.matcher(saltarComentarios(texto));
        if (!enc.find()) {
            throw new ToolException("El código debe empezar con PROCEDURE, FUNCTION, PACKAGE o PACKAGE BODY"
                    + " seguido del nombre: " + fuente);
        }
        String nombreEnTexto = enc.group(2).replace("\"", "");
        if (!nombreEnTexto.equalsIgnoreCase(nombrePu)) {
            throw new ToolException("El código declara " + nombreEnTexto + " pero el program unit indicado es "
                    + nombrePu + ". Deben coincidir.");
        }
        return new Cambio(false, crear, nombrePu, texto, tipoDesdeEncabezado(enc.group(1)), null);
    }

    private static Cambio cambioTrigger(String rutaTrigger, Path fuente, boolean crear)
            throws ToolException, IOException {
        String[] partes = partesDeTrigger(rutaTrigger);
        if (!Files.isRegularFile(fuente)) {
            throw new ToolException("No existe el archivo con el código: " + fuente);
        }
        String texto = leerFuente(fuente);
        if (texto.trim().isEmpty()) {
            throw new ToolException("El archivo con el código está vacío: " + fuente);
        }
        return new Cambio(true, crear, rutaTrigger, texto, 0, partes);
    }

    private static void write(String modulo, String nombrePu, Path fuente, boolean crear)
            throws ToolException, IOException {
        aplicarCambios(modulo, java.util.Collections.singletonList(cambioPu(nombrePu, fuente, crear)));
    }

    private static void writeTrigger(String modulo, String rutaTrigger, Path fuente, boolean crear)
            throws ToolException, IOException {
        aplicarCambios(modulo, java.util.Collections.singletonList(cambioTrigger(rutaTrigger, fuente, crear)));
    }

    /**
     * apply: varios cambios de código en una sola operación. Los argumentos van de tres en tres:
     * operación (write, create, write-trigger, create-trigger), objetivo y archivo. Se aplican todos
     * en memoria, se compila una vez y se guarda una vez; si algo falla, no se guarda ninguno.
     */
    private static void apply(String modulo, List<String> args) throws ToolException, IOException {
        if (args.isEmpty() || args.size() % 3 != 0) {
            throw new ToolException("apply espera grupos de tres argumentos: <operación> <objetivo> <archivo.sql>.");
        }
        List<Cambio> cambios = new ArrayList<>();
        for (int i = 0; i < args.size(); i += 3) {
            String objetivo = args.get(i + 1);
            Path fuente = Paths.get(args.get(i + 2));
            switch (args.get(i).toLowerCase(Locale.ROOT)) {
                case "write": cambios.add(cambioPu(objetivo, fuente, false)); break;
                case "create": cambios.add(cambioPu(objetivo, fuente, true)); break;
                case "write-trigger": cambios.add(cambioTrigger(objetivo, fuente, false)); break;
                case "create-trigger": cambios.add(cambioTrigger(objetivo, fuente, true)); break;
                default: throw new ToolException("Operación no admitida en apply: " + args.get(i)
                        + ". Use write, create, write-trigger o create-trigger.");
            }
        }
        aplicarCambios(modulo, cambios);
    }

    private static void aplicarCambios(String modulo, List<Cambio> cambios) throws ToolException, IOException {
        Path ruta = rutaModulo(modulo);
        boolean forma = esForma(ruta);
        Set<String> claves = new TreeSet<>();
        for (Cambio c : cambios) {
            if (c.esTrigger && !forma) {
                throw new ToolException("Los triggers solo existen en formas .fmb: " + ruta.getFileName());
            }
            if (!claves.add(c.clave())) {
                throw new ToolException("Hay más de un cambio para " + c.clave() + " en la misma operación.");
            }
        }

        precargarOciDeForms();

        // Si falta una librería adjunta o un objeto subclasificado, guardar dañaría esas referencias.
        Jdapi.setFailLibraryLoad(true);
        Jdapi.setFailSubclassLoad(true);

        if (forma) {
            escribirForma(ruta, modulo, cambios);
        } else {
            escribirLibreria(ruta, modulo, cambios);
        }

        String falta = " Falta generar el " + (forma ? ".fmx" : ".plx") + ".";
        if (cambios.size() == 1) {
            Cambio c = cambios.get(0);
            System.err.println((c.crear ? "Creado " : "Modificado ") + c.descripcion() + " en " + ruta
                    + ". Compilado y verificado." + falta);
        } else {
            for (Cambio c : cambios) {
                System.err.println("  " + (c.crear ? "Creado " : "Modificado ") + c.descripcion());
            }
            System.err.println(cambios.size() + " cambios aplicados en " + ruta
                    + ". Compilado una sola vez y verificado." + falta);
        }
    }

    private static void escribirForma(Path ruta, String modulo, List<Cambio> cambios)
            throws ToolException, IOException {
        FormModule forma = (FormModule) abrir(ruta);
        boolean destruida = false;
        try {
            for (Cambio c : cambios) {
                aplicarEnForma(forma, c, modulo);
            }
            destruida = true;   // compilarYGuardarForma siempre libera la forma
            compilarYGuardarForma(forma, ruta);
        } finally {
            if (!destruida) {
                destruir(forma);
            }
        }

        // Reabrir y confirmar que cada objeto quedó con el texto enviado.
        FormModule guardada = (FormModule) abrir(ruta);
        try {
            for (Cambio c : cambios) {
                String real = null;
                if (c.esTrigger) {
                    Trigger t = buscarTrigger(guardada, c.partes);
                    real = t == null ? null : t.getTriggerText();
                } else {
                    List<ProgramUnit> pus = buscar(guardada, c.objetivo, c.tipo);
                    real = pus.size() == 1 ? pus.get(0).getProgramUnitText() : null;
                }
                if (!c.texto.equals(real)) {
                    throw new ToolException("Se guardó " + ruta + " pero al reabrirla " + c.descripcion()
                            + " no tiene el texto esperado. Revise la forma.");
                }
            }
        } finally {
            destruir(guardada);
        }
    }

    /** Aplica un cambio sobre la forma abierta, en memoria. */
    private static void aplicarEnForma(FormModule forma, Cambio c, String modulo) throws ToolException {
        if (!c.esTrigger) {
            List<ProgramUnit> mismoNombre = buscar(forma, c.objetivo, null);
            List<ProgramUnit> exactos = buscar(forma, c.objetivo, c.tipo);
            validarDestino(c.crear, !exactos.isEmpty(), describir(mismoNombre), c.objetivo, c.tipo, modulo);
            ProgramUnit pu = c.crear
                    ? new ProgramUnit(forma, c.objetivo.toUpperCase(Locale.ROOT))
                    : exactos.get(0);
            pu.setProgramUnitText(c.texto);
            return;
        }
        JdapiObject dueno = duenoDeTrigger(forma, c.partes);
        Trigger t = buscarTrigger(forma, c.partes);
        if (c.crear && t != null) {
            throw new ToolException("Ya existe el trigger " + c.objetivo + ". Use write-trigger para modificarlo.");
        }
        if (!c.crear && t == null) {
            throw new ToolException("No existe el trigger " + c.objetivo + " en " + modulo
                    + ". Use create-trigger para agregarlo.");
        }
        if (c.crear) {
            String nombre = c.partes[c.partes.length - 1].toUpperCase(Locale.ROOT);
            if (dueno instanceof FormModule) {
                t = new Trigger((FormModule) dueno, nombre);
            } else if (dueno instanceof Block) {
                t = new Trigger((Block) dueno, nombre);
            } else {
                t = new Trigger((Item) dueno, nombre);
            }
        } else if (t.isSubclassed()) {
            System.err.println("AVISO: " + c.objetivo + " hereda de otro objeto (subclase o clase de propiedades);"
                    + " al escribirlo, su código deja de heredarse.");
        }
        t.setTriggerText(c.texto);
    }

    /**
     * Compila todo el PL/SQL de la forma ya modificada en memoria y, si compila, la guarda en una
     * carpeta temporal y reemplaza el original. Siempre libera la forma, falle o no.
     */
    private static void compilarYGuardarForma(FormModule forma, Path ruta) throws ToolException, IOException {
        try {
            boolean conBd = conectarSiHayCredencial();
            try {
                forma.compile_all();
            } catch (JdapiException ex) {
                String detalle = detalleDeCompilacion(forma, ruta);
                throw new ToolException("La compilación falló; " + ruta.getFileName() + " NO se modificó."
                        + System.lineSeparator() + detalle + notaSinBd(conBd));
            }
        } catch (ToolException | RuntimeException ex) {
            destruir(forma);
            throw ex;
        }
        guardarYLiberarForma(forma, ruta);
    }

    /**
     * Guarda la forma en una carpeta temporal y reemplaza el original, para no dejar el .fmb a
     * medio escribir si JDAPI falla. Siempre libera la forma, falle o no.
     */
    private static void guardarYLiberarForma(FormModule forma, Path ruta) throws IOException {
        boolean destruida = false;
        try {
            Path tmpDir = Files.createTempDirectory(ruta.getParent(), ".pu_tmp_");
            Path tmp = tmpDir.resolve(ruta.getFileName());
            try {
                forma.save(tmp.toString());
                destruir(forma);
                destruida = true;
                try {
                    Files.move(tmp, ruta, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException ex) {
                    Files.move(tmp, ruta, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(tmp);
                Files.deleteIfExists(tmpDir);
            }
        } finally {
            if (!destruida) {
                destruir(forma);
            }
        }
    }

    // ---------------------- Alertas de formas -------------------------

    /** Propiedades de una alerta que se muestran y se pueden modificar (nombres de JDAPI). */
    private static final String[] PROPS_ALERTA = {
        "Title", "AlertMessage", "AlertStyle", "Button1Label", "Button2Label", "Button3Label",
        "DefaultAlertButton", "Comment", "VisualAttributeName", "ForegroundColor", "BackColor",
        "FillPattern", "FontName", "FontSize", "FontWeight", "FontStyle", "FontSpacing"
    };

    /** Propiedades informativas de solo lectura: de dónde hereda la alerta. */
    private static final String[] PROPS_ALERTA_ORIGEN = {"ParentName", "ParentModule", "ParentFilename"};

    private static List<Alert> alertasDe(FormModule forma) {
        List<Alert> lista = new ArrayList<>();
        JdapiIterator it = forma.getAlerts();
        while (it != null && it.hasNext()) {
            lista.add((Alert) it.next());
        }
        return lista;
    }

    private static Alert buscarAlerta(FormModule forma, String nombre, String modulo) throws ToolException {
        for (Alert a : alertasDe(forma)) {
            if (a.getName().equalsIgnoreCase(nombre)) {
                return a;
            }
        }
        throw new ToolException("No existe la alerta " + nombre + " en " + modulo);
    }

    private static JdapiMetaProperty metaDe(JdapiObject obj, String nombre) {
        JdapiIterator it = obj.getMetaProperties();
        while (it != null && it.hasNext()) {
            JdapiMetaProperty m = (JdapiMetaProperty) it.next();
            if (m.getPropertyName().equalsIgnoreCase(nombre)) {
                return m;
            }
        }
        return null;
    }

    /** Valor de una propiedad como texto; los enumerados se muestran por nombre (p. ej. Note). */
    private static String leerPropiedad(JdapiObject obj, JdapiMetaProperty m) {
        int id = m.getPropertyId();
        Class<?> tipo = m.getPropertyType();
        if (tipo == String.class) {
            String s = obj.getStringProperty(id);
            return s == null ? "" : s;
        }
        if (tipo == Boolean.class) {
            return Boolean.toString(obj.getBooleanProperty(id));
        }
        if (tipo == Integer.class) {
            int v = obj.getIntegerProperty(id);
            int[] permitidos = m.getAllowedValues();
            if (permitidos != null && permitidos.length > 0) {
                String nombre = JdapiMetaProperty.getPropertyValueName(id, v);
                if (nombre != null && !nombre.trim().isEmpty()) {
                    return nombre.trim();
                }
            }
            if (m.getPropertyName().equals("FontSize")) {
                // centésimas de punto -> puntos, como se ve en Forms
                return v % 100 == 0 ? Integer.toString(v / 100) : Double.toString(v / 100.0);
            }
            return Integer.toString(v);
        }
        return "";
    }

    private static void escribirPropiedad(JdapiObject obj, JdapiMetaProperty m, String valor) throws ToolException {
        int id = m.getPropertyId();
        Class<?> tipo = m.getPropertyType();
        String nombre = m.getPropertyName();
        if (tipo == String.class) {
            obj.setStringProperty(id, valor);
        } else if (tipo == Boolean.class) {
            if (!valor.equalsIgnoreCase("true") && !valor.equalsIgnoreCase("false")) {
                throw new ToolException(nombre + " solo acepta true o false.");
            }
            obj.setBooleanProperty(id, Boolean.parseBoolean(valor));
        } else if (tipo == Integer.class) {
            int[] permitidos = m.getAllowedValues();
            if (permitidos != null && permitidos.length > 0) {
                StringBuilder opciones = new StringBuilder();
                for (int p : permitidos) {
                    String n = JdapiMetaProperty.getPropertyValueName(id, p);
                    n = n == null ? Integer.toString(p) : n.trim();
                    // Solo por nombre: los números internos no coinciden con lo que se ve en Forms.
                    if (n.equalsIgnoreCase(valor.trim())) {
                        obj.setIntegerProperty(id, p);
                        return;
                    }
                    opciones.append(opciones.length() > 0 ? ", " : "").append(n);
                }
                throw new ToolException(nombre + " no acepta \"" + valor + "\". Valores posibles: " + opciones + ".");
            }
            try {
                if (nombre.equals("FontSize")) {
                    // JDAPI guarda el tamaño en centésimas de punto; aquí se usa en puntos, como en Forms.
                    double puntos = Double.parseDouble(valor.trim());
                    if (puntos <= 0 || puntos > 500) {
                        throw new ToolException("FontSize debe estar en puntos, por ejemplo 8.");
                    }
                    obj.setIntegerProperty(id, (int) Math.round(puntos * 100));
                } else {
                    obj.setIntegerProperty(id, Integer.parseInt(valor.trim()));
                }
            } catch (NumberFormatException ex) {
                throw new ToolException(nombre + " debe ser un número.");
            }
        } else {
            throw new ToolException("La propiedad " + nombre + " no se puede modificar con esta herramienta.");
        }
    }

    /** Los saltos de línea se muestran y se reciben como \n para que cada propiedad quepa en una línea. */
    private static String escapar(String s) {
        return s.replace("\\", "\\\\").replace("\r\n", "\n").replace("\r", "\n").replace("\n", "\\n");
    }

    private static String desescapar(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\\' && i + 1 < s.length() && (s.charAt(i + 1) == 'n' || s.charAt(i + 1) == '\\')) {
                sb.append(s.charAt(i + 1) == 'n' ? '\n' : '\\');
                i++;
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static void listAlerts(String modulo) throws ToolException {
        FormModule forma = abrirForma(modulo);
        try {
            PrintStream out = salidaUtf8();
            for (Alert a : alertasDe(forma)) {
                JdapiMetaProperty estilo = metaDe(a, "AlertStyle");
                String mensaje = a.getAlertMessage();
                out.println(a.getName() + "\t" + (estilo == null ? "" : leerPropiedad(a, estilo))
                        + "\t" + escapar(mensaje == null ? "" : mensaje));
            }
            out.flush();
        } finally {
            destruir(forma);
        }
    }

    private static void readAlert(String modulo, String nombre) throws ToolException {
        FormModule forma = abrirForma(modulo);
        try {
            Alert a = buscarAlerta(forma, nombre, modulo);
            PrintStream out = salidaUtf8();
            out.println("Name = " + a.getName());
            if (a.isSubclassed()) {
                out.println("Subclassed = true");
                for (String p : PROPS_ALERTA_ORIGEN) {
                    JdapiMetaProperty m = metaDe(a, p);
                    if (m != null) {
                        out.println(p + " = " + escapar(leerPropiedad(a, m)));
                    }
                }
            }
            for (String p : PROPS_ALERTA) {
                JdapiMetaProperty m = metaDe(a, p);
                if (m == null) {
                    continue;
                }
                String estado = "";
                if (a.hasInheritedProperty(m.getPropertyId())) {
                    estado = "   [heredada]";
                } else if (a.hasOverriddenProperty(m.getPropertyId())) {
                    estado = "   [sobrescrita]";
                }
                out.println(m.getPropertyName() + " = " + escapar(leerPropiedad(a, m)) + estado);
            }
            out.flush();
        } finally {
            destruir(forma);
        }
    }

    /**
     * Modifica propiedades de una alerta, o la crea (vacía o como copia de otra de la misma forma,
     * con CopyFrom=OTRA) y luego le aplica las propiedades. No compila: una alerta no tiene PL/SQL.
     */
    private static void writeAlert(String modulo, String nombre, List<String> asignaciones, boolean crear)
            throws ToolException, IOException {
        Path ruta = rutaModulo(modulo);
        if (!esForma(ruta)) {
            throw new ToolException("Las alertas solo existen en formas .fmb: " + ruta.getFileName());
        }
        if (crear && !nombre.matches("[A-Za-z][A-Za-z0-9_$#]{0,29}")) {
            throw new ToolException("Nombre de alerta inválido: " + nombre
                    + ". Debe empezar con letra, usar solo letras, dígitos, _ $ # y tener hasta 30 caracteres.");
        }
        String copiarDe = null;
        // propiedad (nombre canónico) -> valor ya desescapado, en el orden recibido
        java.util.Map<String, String> cambios = new java.util.LinkedHashMap<>();
        for (String asignacion : asignaciones) {
            int igual = asignacion.indexOf('=');
            if (igual <= 0) {
                throw new ToolException("Se esperaba Propiedad=valor y llegó: " + asignacion);
            }
            String prop = asignacion.substring(0, igual).trim();
            if (crear && prop.equalsIgnoreCase("CopyFrom")) {
                copiarDe = asignacion.substring(igual + 1).trim();
                continue;
            }
            String canonica = null;
            for (String p : PROPS_ALERTA) {
                if (p.equalsIgnoreCase(prop)) {
                    canonica = p;
                }
            }
            if (canonica == null) {
                throw new ToolException("Propiedad no modificable: " + prop + ". Se pueden modificar: "
                        + String.join(", ", PROPS_ALERTA) + ".");
            }
            cambios.put(canonica, desescapar(asignacion.substring(igual + 1)));
        }

        Jdapi.setFailLibraryLoad(true);
        Jdapi.setFailSubclassLoad(true);

        java.util.Map<String, String> esperados = new java.util.LinkedHashMap<>();
        FormModule forma = (FormModule) abrir(ruta);
        boolean liberada = false;
        try {
            Alert a;
            if (crear) {
                for (Alert existente : alertasDe(forma)) {
                    if (existente.getName().equalsIgnoreCase(nombre)) {
                        throw new ToolException("Ya existe la alerta " + nombre + ". Use write-alert para modificarla.");
                    }
                }
                String nombreNuevo = nombre.toUpperCase(Locale.ROOT);
                a = copiarDe == null
                        ? new Alert(forma, nombreNuevo)
                        : (Alert) buscarAlerta(forma, copiarDe, modulo).clone(forma, nombreNuevo);
            } else {
                a = buscarAlerta(forma, nombre, modulo);
            }
            for (java.util.Map.Entry<String, String> c : cambios.entrySet()) {
                JdapiMetaProperty m = metaDe(a, c.getKey());
                if (m == null || !m.allowSet()) {
                    throw new ToolException("La propiedad " + c.getKey() + " no se puede modificar en esta alerta.");
                }
                if (!crear && a.hasInheritedProperty(m.getPropertyId())) {
                    System.err.println("AVISO: " + c.getKey() + " se heredaba de " + a.getParentName()
                            + "; al modificarla queda sobrescrita en esta forma.");
                }
                escribirPropiedad(a, m, c.getValue());
                esperados.put(c.getKey(), leerPropiedad(a, m));
            }
            liberada = true;   // guardarYLiberarForma siempre libera la forma
            guardarYLiberarForma(forma, ruta);
        } finally {
            if (!liberada) {
                destruir(forma);
            }
        }

        // Reabrir y confirmar que cada propiedad quedó con el valor pedido.
        FormModule guardada = (FormModule) abrir(ruta);
        try {
            Alert a = buscarAlerta(guardada, nombre, modulo);
            for (java.util.Map.Entry<String, String> e : esperados.entrySet()) {
                String real = leerPropiedad(a, metaDe(a, e.getKey()));
                if (!e.getValue().equals(real)) {
                    throw new ToolException("Se guardó " + ruta + " pero al reabrirla " + e.getKey()
                            + " de la alerta " + nombre + " no tiene el valor esperado. Revise la forma.");
                }
            }
        } finally {
            destruir(guardada);
        }
        System.err.println((crear ? "Creada" : "Modificada") + " la alerta " + nombre.toUpperCase(Locale.ROOT)
                + " en " + ruta
                + (copiarDe == null ? "" : ", como copia de " + copiarDe.toUpperCase(Locale.ROOT))
                + (esperados.isEmpty() ? "" : " (" + String.join(", ", esperados.keySet()) + ")")
                + ". Verificado. Falta generar el .fmx.");
    }

    // ---------------------- Propiedades de bloques, items, ventanas y canvas -------------------------

    private static JdapiObject buscarPorNombre(JdapiIterator it, String nombre, String descripcion)
            throws ToolException {
        List<String> existentes = new ArrayList<>();
        while (it != null && it.hasNext()) {
            JdapiObject o = (JdapiObject) it.next();
            if (o.getName().equalsIgnoreCase(nombre)) {
                return o;
            }
            existentes.add(o.getName());
        }
        throw new ToolException("No existe " + descripcion + " " + nombre + ". "
                + (existentes.isEmpty() ? "No hay ninguno." : "Existen: " + String.join(", ", existentes) + "."));
    }

    private static JdapiObject buscarObjeto(FormModule forma, String clase, String objeto) throws ToolException {
        switch (clase.toLowerCase(Locale.ROOT)) {
            case "block":
                return buscarPorNombre(forma.getBlocks(), objeto, "el bloque");
            case "window":
                return buscarPorNombre(forma.getWindows(), objeto, "la ventana");
            case "canvas":
                return buscarPorNombre(forma.getCanvases(), objeto, "el canvas");
            case "item":
                String[] partes = objeto.split("\\.", -1);
                if (partes.length != 2 || partes[0].trim().isEmpty() || partes[1].trim().isEmpty()) {
                    throw new ToolException("Un item se indica como BLOQUE.ITEM y llegó: " + objeto);
                }
                Block bloque = (Block) buscarPorNombre(forma.getBlocks(), partes[0], "el bloque");
                return buscarPorNombre(bloque.getItems(), partes[1], "en el bloque " + bloque.getName() + " el item");
            default:
                throw new ToolException("Clase de objeto no admitida: " + clase
                        + ". Use block, item, window o canvas.");
        }
    }

    private static boolean tipoLegible(JdapiMetaProperty m) {
        Class<?> tipo = m.getPropertyType();
        return tipo == String.class || tipo == Boolean.class || tipo == Integer.class;
    }

    /**
     * El nombre no se modifica porque el PL/SQL que lo usa dejaría de funcionar, ni el origen de la
     * herencia (Parent...), que no es un simple valor.
     */
    private static boolean propModificable(JdapiMetaProperty m) {
        String nombre = m.getPropertyName();
        return m.allowSet() && tipoLegible(m) && !nombre.equalsIgnoreCase("Name")
                && !nombre.regionMatches(true, 0, "Parent", 0, 6);
    }

    private static boolean seHereda(JdapiObject obj, JdapiMetaProperty m) {
        try {
            return obj.getPropertyState(m.getPropertyId()) == JdapiObject.PROPERTY_INHERITED_VALUE;
        } catch (RuntimeException ex) {
            return false;   // no todas las propiedades informan su estado
        }
    }

    private static JdapiMetaProperty metaObligatoria(JdapiObject obj, String prop, String objeto) throws ToolException {
        JdapiMetaProperty m = metaDe(obj, prop);
        if (m == null) {
            throw new ToolException("No existe la propiedad " + prop + " en " + objeto
                    + ". Use read-props sin propiedades para ver los nombres.");
        }
        return m;
    }

    private static void readProps(String modulo, String clase, String objeto, List<String> props)
            throws ToolException {
        FormModule forma = abrirForma(modulo);
        try {
            JdapiObject obj = buscarObjeto(forma, clase, objeto);
            List<JdapiMetaProperty> metas = new ArrayList<>();
            if (props.isEmpty()) {
                JdapiIterator it = obj.getMetaProperties();
                while (it != null && it.hasNext()) {
                    JdapiMetaProperty m = (JdapiMetaProperty) it.next();
                    if (tipoLegible(m)) {
                        metas.add(m);
                    }
                }
            } else {
                for (String p : props) {
                    JdapiMetaProperty m = metaObligatoria(obj, p, objeto);
                    if (!tipoLegible(m)) {
                        throw new ToolException("La propiedad " + m.getPropertyName()
                                + " no es un texto, un número ni un valor true/false; no se puede mostrar.");
                    }
                    metas.add(m);
                }
            }
            PrintStream out = salidaUtf8();
            for (JdapiMetaProperty m : metas) {
                String valor;
                try {
                    valor = escapar(leerPropiedad(obj, m));
                } catch (RuntimeException ex) {
                    // Hay propiedades que no aplican a todos los tipos de item.
                    if (!props.isEmpty()) {
                        out.flush();
                        throw new ToolException("No se pudo leer " + m.getPropertyName() + " de " + objeto
                                + ": " + ex.getMessage());
                    }
                    continue;
                }
                out.println(m.getPropertyName() + " = " + valor
                        + (seHereda(obj, m) ? "   [heredada]" : "")
                        + (propModificable(m) ? "" : "   [solo lectura]"));
            }
            out.flush();
        } finally {
            destruir(forma);
        }
    }

    private static void writeProps(String modulo, String clase, String objeto, List<String> asignaciones)
            throws ToolException, IOException {
        java.util.Map<String, String> cambios = new java.util.TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        List<String> orden = new ArrayList<>();
        for (String asignacion : asignaciones) {
            int igual = asignacion.indexOf('=');
            if (igual <= 0) {
                throw new ToolException("Se esperaba Propiedad=valor y llegó: " + asignacion);
            }
            String prop = asignacion.substring(0, igual).trim();
            if (cambios.put(prop, desescapar(asignacion.substring(igual + 1))) != null) {
                throw new ToolException("La propiedad " + prop + " está más de una vez.");
            }
            orden.add(prop);
        }
        cambiarProps(modulo, clase, objeto, orden, cambios);
    }

    private static void inheritProps(String modulo, String clase, String objeto, List<String> props)
            throws ToolException, IOException {
        Set<String> vistas = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (String prop : props) {
            if (prop.indexOf('=') >= 0) {
                throw new ToolException("inherit-props recibe solo nombres de propiedades y llegó: " + prop);
            }
            if (!vistas.add(prop)) {
                throw new ToolException("La propiedad " + prop + " está más de una vez.");
            }
        }
        cambiarProps(modulo, clase, objeto, props, null);
    }

    /**
     * Cambia propiedades de un objeto, guarda sin compilar y reabre la forma para confirmarlas.
     * Con valores escribe el de cada propiedad; sin ellos (null) las devuelve a su valor heredado.
     */
    private static void cambiarProps(String modulo, String clase, String objeto, List<String> orden,
            java.util.Map<String, String> valores) throws ToolException, IOException {
        boolean heredar = valores == null;
        Jdapi.setFailLibraryLoad(true);
        Jdapi.setFailSubclassLoad(true);

        Path ruta = rutaModulo(modulo);
        java.util.Map<String, String> esperados = new java.util.LinkedHashMap<>();
        Set<String> heredadas = new TreeSet<>();
        List<String> resumen = new ArrayList<>();
        FormModule forma = abrirForma(modulo);
        boolean liberada = false;
        try {
            JdapiObject obj = buscarObjeto(forma, clase, objeto);
            for (String prop : orden) {
                JdapiMetaProperty m = metaObligatoria(obj, prop, objeto);
                String nombre = m.getPropertyName();
                if (!propModificable(m)) {
                    throw new ToolException("La propiedad " + nombre + " no se puede modificar con esta herramienta.");
                }
                try {
                    String antes = leerPropiedad(obj, m);
                    if (heredar) {
                        if (seHereda(obj, m)) {
                            System.err.println(nombre + " ya se heredaba; no hay nada que cambiar.");
                            continue;
                        }
                        obj.inheritProperty(m.getPropertyId());
                        if (!seHereda(obj, m)) {
                            throw new ToolException("No se pudo devolver " + nombre
                                    + " al valor heredado en " + objeto + ". La forma puede no heredar ese valor; "
                                    + ruta.getFileName() + " NO se modificó.");
                        }
                    } else {
                        if (seHereda(obj, m)) {
                            System.err.println("AVISO: " + nombre + " se heredaba de otro objeto;"
                                    + " al modificarla queda sobrescrita en esta forma.");
                        }
                        escribirPropiedad(obj, m, valores.get(prop));
                    }
                    String despues = leerPropiedad(obj, m);
                    resumen.add("  " + nombre + ": " + escapar(antes) + " -> " + escapar(despues));
                } catch (JdapiException ex) {
                    throw new ToolException("Forms no aceptó " + (heredar ? "heredar " : "") + nombre + " en " + objeto
                            + ": " + ex.getMessage()
                            + ". " + ruta.getFileName() + " NO se modificó.");
                }
            }
            if (resumen.isEmpty()) {
                System.err.println(ruta.getFileName() + " no se modificó.");
                return;
            }
            // Se leen al final porque cambiar una propiedad puede ajustar otra.
            for (String prop : orden) {
                JdapiMetaProperty m = metaDe(obj, prop);
                esperados.put(m.getPropertyName(), leerPropiedad(obj, m));
                if (seHereda(obj, m)) {
                    heredadas.add(m.getPropertyName());
                }
            }
            liberada = true;   // guardarYLiberarForma siempre libera la forma
            guardarYLiberarForma(forma, ruta);
        } finally {
            if (!liberada) {
                destruir(forma);
            }
        }

        FormModule guardada = (FormModule) abrir(ruta);
        try {
            JdapiObject obj = buscarObjeto(guardada, clase, objeto);
            for (java.util.Map.Entry<String, String> e : esperados.entrySet()) {
                JdapiMetaProperty m = metaDe(obj, e.getKey());
                if (!e.getValue().equals(leerPropiedad(obj, m))
                        || (heredar && heredadas.contains(e.getKey()) && !seHereda(obj, m))) {
                    throw new ToolException("Se guardó " + ruta + " pero al reabrirla " + e.getKey() + " de "
                            + objeto + " no quedó como se esperaba. Revise la forma.");
                }
            }
        } finally {
            destruir(guardada);
        }
        for (String linea : resumen) {
            System.err.println(linea);
        }
        System.err.println("Modificado " + objeto.toUpperCase(Locale.ROOT) + " en " + ruta
                + ". Verificado, sin compilar. Falta generar el .fmx.");
    }

    // ---------------------- Triggers de formas -------------------------

    /**
     * Separa la ruta de un trigger: TRIGGER (de la forma), BLOQUE.TRIGGER o BLOQUE.ITEM.TRIGGER.
     * Los nombres de trigger llevan guiones pero nunca puntos.
     */
    private static String[] partesDeTrigger(String rutaTrigger) throws ToolException {
        String[] partes = rutaTrigger.split("\\.", -1);
        boolean valida = partes.length >= 1 && partes.length <= 3;
        for (String p : partes) {
            valida = valida && !p.trim().isEmpty();
        }
        if (!valida) {
            throw new ToolException("Ruta de trigger inválida: " + rutaTrigger
                    + ". Use TRIGGER, BLOQUE.TRIGGER o BLOQUE.ITEM.TRIGGER.");
        }
        return partes;
    }

    /** Devuelve el objeto dueño del trigger: la forma, un bloque o un item. */
    private static JdapiObject duenoDeTrigger(FormModule forma, String[] partes) throws ToolException {
        if (partes.length == 1) {
            return forma;
        }
        Block bloque = null;
        JdapiIterator bloques = forma.getBlocks();
        while (bloques != null && bloques.hasNext()) {
            Block b = (Block) bloques.next();
            if (b.getName().equalsIgnoreCase(partes[0])) {
                bloque = b;
            }
        }
        if (bloque == null) {
            throw new ToolException("No existe el bloque " + partes[0]);
        }
        if (partes.length == 2) {
            return bloque;
        }
        JdapiIterator items = bloque.getItems();
        while (items != null && items.hasNext()) {
            Item i = (Item) items.next();
            if (i.getName().equalsIgnoreCase(partes[1])) {
                return i;
            }
        }
        throw new ToolException("No existe el item " + partes[1] + " en el bloque " + partes[0]);
    }

    private static List<Trigger> triggersDe(JdapiObject dueno) {
        JdapiIterator it;
        if (dueno instanceof FormModule) {
            it = ((FormModule) dueno).getTriggers();
        } else if (dueno instanceof Block) {
            it = ((Block) dueno).getTriggers();
        } else {
            it = ((Item) dueno).getTriggers();
        }
        List<Trigger> lista = new ArrayList<>();
        while (it != null && it.hasNext()) {
            lista.add((Trigger) it.next());
        }
        return lista;
    }

    private static Trigger buscarTrigger(FormModule forma, String[] partes) throws ToolException {
        String nombre = partes[partes.length - 1];
        for (Trigger t : triggersDe(duenoDeTrigger(forma, partes))) {
            if (t.getName().equalsIgnoreCase(nombre)) {
                return t;
            }
        }
        return null;
    }

    private static FormModule abrirForma(String modulo) throws ToolException {
        Path ruta = rutaModulo(modulo);
        if (!esForma(ruta)) {
            throw new ToolException("Este comando solo trabaja con formas .fmb: " + ruta.getFileName());
        }
        return (FormModule) abrir(ruta);
    }

    private static void listTriggers(String modulo) throws ToolException {
        FormModule forma = abrirForma(modulo);
        try {
            PrintStream out = salidaUtf8();
            for (Trigger t : triggersDe(forma)) {
                out.println(t.getName());
            }
            JdapiIterator bloques = forma.getBlocks();
            while (bloques != null && bloques.hasNext()) {
                Block b = (Block) bloques.next();
                for (Trigger t : triggersDe(b)) {
                    out.println(b.getName() + "." + t.getName());
                }
                JdapiIterator items = b.getItems();
                while (items != null && items.hasNext()) {
                    Item i = (Item) items.next();
                    for (Trigger t : triggersDe(i)) {
                        out.println(b.getName() + "." + i.getName() + "." + t.getName());
                    }
                }
            }
            out.flush();
        } finally {
            destruir(forma);
        }
    }

    private static void readTrigger(String modulo, String rutaTrigger, Path destino)
            throws ToolException, IOException {
        String[] partes = partesDeTrigger(rutaTrigger);
        FormModule forma = abrirForma(modulo);
        try {
            Trigger t = buscarTrigger(forma, partes);
            if (t == null) {
                throw new ToolException("No existe el trigger " + rutaTrigger + " en " + modulo);
            }
            String texto = t.getTriggerText();
            if (texto == null) {
                texto = "";
            }
            if (destino != null) {
                FileHelper.writeStringToFile(destino, texto);
            } else {
                PrintStream out = salidaUtf8();
                out.print(texto);
                out.flush();
            }
        } finally {
            destruir(forma);
        }
    }

    private static void validarDestino(boolean crear, boolean existe, String tiposConEseNombre,
            String nombrePu, int tipo, String modulo) throws ToolException {
        if (crear && existe) {
            throw new ToolException("Ya existe " + nombrePu + " (" + nombreTipo(tipo)
                    + "). Use write para modificarlo.");
        }
        if (!crear && !existe) {
            throw new ToolException("No existe " + nombrePu + " (" + nombreTipo(tipo) + ") en " + modulo
                    + (tiposConEseNombre.isEmpty() ? "" : "; con ese nombre hay: " + tiposConEseNombre)
                    + ". Use create para agregarlo.");
        }
    }

    private static String notaSinBd(boolean conBd) {
        return conBd ? "" : System.lineSeparator() + "Nota: se compiló sin conexión a base de datos;"
                + " las referencias a tablas o paquetes de la base fallan en ese caso.";
    }

    // ---------------------- Librerías .pll (vía frmcmp) -------------------------

    /** Un program unit leído de la librería: nombre, tipo y texto. */
    private static final class Unidad {
        final String nombre;
        final int tipo;
        String texto;

        Unidad(String nombre, int tipo, String texto) {
            this.nombre = nombre;
            this.tipo = tipo;
            this.texto = texto == null ? "" : texto;
        }

        String clave() {
            return nombre.toUpperCase(Locale.ROOT) + ":" + nombreTipo(tipo);
        }
    }

    /**
     * JDAPI no guarda librerías, así que se arma un .pld con el texto de todos los program units
     * (con el cambio aplicado), frmcmp lo convierte en un .pll nuevo dentro de una carpeta temporal
     * y, solo si ese .pll tiene exactamente lo esperado y compila, reemplaza al original.
     */
    private static void escribirLibreria(Path ruta, String modulo, List<Cambio> cambios)
            throws ToolException, IOException {
        List<Unidad> unidades = new ArrayList<>();
        List<String> adjuntas = new ArrayList<>();      // como se escriben en el .pld
        Set<String> nombresAdjuntas = new TreeSet<>();  // para verificar

        PlsqlModule original = (PlsqlModule) abrir(ruta);
        try {
            JdapiIterator it = original.getAttachedLibraries();
            while (it != null && it.hasNext()) {
                AttachedLibrary al = (AttachedLibrary) it.next();
                String loc = al.getLibraryLocation();
                adjuntas.add(loc == null || loc.trim().isEmpty() ? al.getName() : loc.trim());
                nombresAdjuntas.add(al.getName().toUpperCase(Locale.ROOT));
            }
            for (ProgramUnit pu : programUnits(original)) {
                unidades.add(new Unidad(pu.getName(), pu.getProgramUnitType(), pu.getProgramUnitText()));
            }
        } finally {
            destruir(original);
        }

        for (Cambio c : cambios) {
            Unidad destino = null;
            StringBuilder tiposConEseNombre = new StringBuilder();
            for (Unidad u : unidades) {
                if (u.nombre.equalsIgnoreCase(c.objetivo)) {
                    tiposConEseNombre.append(tiposConEseNombre.length() > 0 ? ", " : "").append(nombreTipo(u.tipo));
                    if (u.tipo == c.tipo) {
                        destino = u;
                    }
                }
            }
            validarDestino(c.crear, destino != null, tiposConEseNombre.toString(), c.objetivo, c.tipo, modulo);
            if (c.crear) {
                unidades.add(new Unidad(c.objetivo.toUpperCase(Locale.ROOT), c.tipo, c.texto));
            } else {
                destino.texto = c.texto;
            }
        }

        // El .pld se escribe en la codificación ANSI de Windows, la que usa Forms con el NLS_LANG habitual.
        StringBuilder pld = new StringBuilder();
        for (String adjunta : adjuntas) {
            pld.append(".attach LIBRARY ").append(adjunta).append(" END NOCONFIRM\r\n");
        }
        for (Unidad u : unidades) {
            pld.append("\r\n").append(sinEspaciosFinales(u.texto).replace("\n", "\r\n")).append("\r\n");
        }
        Charset ansi = charsetAnsi();
        if (!ansi.newEncoder().canEncode(pld)) {
            throw new ToolException("El código tiene caracteres que no existen en " + ansi.name()
                    + "; no se puede regenerar la librería. " + ruta.getFileName() + " no se tocó.");
        }

        String archivo = ruta.getFileName().toString();
        String base = archivo.substring(0, archivo.lastIndexOf('.'));
        Path tmpDir = Files.createTempDirectory(ruta.getParent(), ".pu_tmp_");
        try {
            Path tmpPll = tmpDir.resolve(archivo);
            Files.write(tmpDir.resolve(base + ".pld"), pld.toString().getBytes(ansi));

            int rc = frmcmp(tmpDir, ruta.getParent(), "module=" + base + ".pld", "parse=yes");
            if (rc != 0 || !Files.isRegularFile(tmpPll)) {
                throw new ToolException("frmcmp no pudo regenerar la librería (código " + rc + "); "
                        + archivo + " NO se modificó." + System.lineSeparator() + leerErr(tmpDir, base));
            }

            PlsqlModule nueva = (PlsqlModule) abrir(tmpPll);
            try {
                String diferencia = compararLibreria(nueva, unidades, nombresAdjuntas);
                if (diferencia != null) {
                    throw new ToolException("La librería regenerada no coincide con lo esperado (" + diferencia
                            + "); " + archivo + " NO se modificó. Suele indicar un error de sintaxis, o texto fuera del"
                            + " program unit (por ejemplo comentarios después del END final), que las librerías"
                            + " no conservan.");
                }
                boolean conBd = conectarSiHayCredencial();
                try {
                    nueva.compile();
                } catch (JdapiException ex) {
                    destruir(nueva);
                    nueva = null;
                    // JDAPI no da el detalle en librerías; frmcmp sí. Se corre sin conexión
                    // para no pasar la credencial por la línea de comandos.
                    Files.deleteIfExists(tmpDir.resolve(base + ".err"));
                    frmcmp(tmpDir, ruta.getParent(), "module=" + archivo, "compile_all=yes");
                    throw new ToolException("La compilación falló; " + archivo + " NO se modificó."
                            + System.lineSeparator() + leerErr(tmpDir, base) + notaSinBd(conBd)
                            + (conBd ? System.lineSeparator() + "Nota: el detalle se obtuvo sin conexión a base de"
                                    + " datos; puede incluir errores por objetos de la base que sí existen." : ""));
                }
            } finally {
                if (nueva != null) {
                    destruir(nueva);
                }
            }

            try {
                Files.move(tmpPll, ruta, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(tmpPll, ruta, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            FileHelper.clearFolderIfExists(tmpDir);
        }
    }

    /** Devuelve null si la librería tiene exactamente las unidades y adjuntas esperadas; si no, qué difiere. */
    private static String compararLibreria(PlsqlModule lib, List<Unidad> esperadas, Set<String> adjuntasEsperadas) {
        Set<String> adjuntas = new TreeSet<>();
        JdapiIterator it = lib.getAttachedLibraries();
        while (it != null && it.hasNext()) {
            adjuntas.add(((AttachedLibrary) it.next()).getName().toUpperCase(Locale.ROOT));
        }
        if (!adjuntas.equals(adjuntasEsperadas)) {
            return "librerías adjuntas " + adjuntas + " en vez de " + adjuntasEsperadas;
        }

        List<ProgramUnit> reales = programUnits(lib);
        Set<String> pendientes = new TreeSet<>();
        for (Unidad u : esperadas) {
            pendientes.add(u.clave());
        }
        for (ProgramUnit pu : reales) {
            Unidad real = new Unidad(pu.getName(), pu.getProgramUnitType(), pu.getProgramUnitText());
            Unidad esperada = null;
            for (Unidad u : esperadas) {
                if (u.clave().equals(real.clave())) {
                    esperada = u;
                }
            }
            if (esperada == null) {
                return "apareció " + real.clave();
            }
            if (!sinEspaciosFinales(esperada.texto).equals(sinEspaciosFinales(real.texto))) {
                return "cambió el texto de " + real.clave();
            }
            pendientes.remove(real.clave());
        }
        if (!pendientes.isEmpty() || reales.size() != esperadas.size()) {
            return "faltan o sobran program units: " + pendientes;
        }
        return null;
    }

    /** Ejecuta frmcmp sobre una librería dentro de dir, sin conexión a base de datos. */
    private static int frmcmp(Path dir, Path dirOriginal, String... opciones) throws ToolException, IOException {
        List<String> cmd = new ArrayList<>();
        cmd.add("frmcmp");
        for (String o : opciones) {
            cmd.add(o);
        }
        cmd.add("module_type=library");
        cmd.add("batch=yes");
        cmd.add("logon=no");
        cmd.add("window_state=minimize");

        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.directory(dir.toFile());
        pb.redirectErrorStream(true);
        pb.redirectOutput(dir.resolve("frmcmp.out").toFile());
        // Las librerías adjuntas suelen estar junto a la original, no en la carpeta temporal.
        // Definir la variable oculta el FORMS_PATH del registro, así que hay que incluirlo.
        String formsPath = pb.environment().get("FORMS_PATH");
        if (formsPath == null || formsPath.isEmpty()) {
            formsPath = formsPathDelRegistro();
        }
        pb.environment().put("FORMS_PATH", dirOriginal + (formsPath.isEmpty()
                ? "" : File.pathSeparator + formsPath));
        Process p;
        try {
            p = pb.start();
        } catch (IOException ex) {
            throw new ToolException("No se pudo ejecutar frmcmp; debe estar en el PATH para modificar librerías .pll.");
        }
        try {
            if (!p.waitFor(10, TimeUnit.MINUTES)) {
                p.destroyForcibly();
                throw new ToolException("frmcmp no terminó en 10 minutos; se canceló.");
            }
        } catch (InterruptedException ex) {
            p.destroyForcibly();
            Thread.currentThread().interrupt();
            throw new ToolException("Se interrumpió la ejecución de frmcmp.");
        }
        return p.exitValue();
    }

    /**
     * FORMS_PATH configurado en el registro de Windows (HKLM\SOFTWARE\ORACLE\KEY_*), que es de
     * donde lo toma Forms cuando no hay variable de entorno. Vacío si no se puede leer.
     */
    private static String formsPathDelRegistro() {
        StringBuilder sb = new StringBuilder();
        try {
            Process p = new ProcessBuilder("reg", "query", "HKLM\\SOFTWARE\\ORACLE", "/s", "/v", "FORMS_PATH")
                    .redirectErrorStream(true).start();
            p.getOutputStream().close();
            try (java.io.BufferedReader r = new java.io.BufferedReader(
                    new java.io.InputStreamReader(p.getInputStream(), charsetAnsi()))) {
                Pattern valor = Pattern.compile("^\\s*FORMS_PATH\\s+REG_(?:EXPAND_)?SZ\\s+(.*\\S)\\s*$");
                String linea;
                while ((linea = r.readLine()) != null) {
                    Matcher m = valor.matcher(linea);
                    if (m.matches()) {
                        sb.append(sb.length() > 0 ? File.pathSeparator : "").append(m.group(1));
                    }
                }
            }
            p.waitFor(30, TimeUnit.SECONDS);
        } catch (IOException ex) {
            LOG.log(Level.FINE, "No se pudo leer FORMS_PATH del registro", ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
        return sb.toString();
    }

    private static String leerErr(Path dir, String base) {
        Path err = dir.resolve(base + ".err");
        try {
            if (Files.isRegularFile(err)) {
                return new String(Files.readAllBytes(err), charsetAnsi()).trim();
            }
        } catch (IOException ex) {
            LOG.log(Level.WARNING, "No se pudo leer " + err, ex);
        }
        return "(frmcmp no entregó el detalle del error)";
    }

    /** Codificación ANSI de Windows (en Java 18+ el charset por defecto ya no lo es). */
    private static Charset charsetAnsi() {
        try {
            return Charset.forName(System.getProperty("sun.jnu.encoding"));
        } catch (Exception ex) {
            return Charset.defaultCharset();
        }
    }

    private static String sinEspaciosFinales(String s) {
        return s.replace("\r\n", "\n").replace('\r', '\n').replaceAll("\\s+$", "");
    }

    // ---------------------- Compilación -------------------------

    /**
     * Carga el oci.dll de la instalación de Forms antes de que JDAPI lo necesite. Si en el PATH hay
     * otro cliente Oracle antes (p. ej. "Oracle Client for Microsoft Tools"), Windows tomaría ese
     * oci.dll y la JVM se cae al conectar. Una DLL ya cargada gana sobre la búsqueda en el PATH.
     */
    private static void precargarOciDeForms() {
        String path = System.getenv("PATH");
        if (path == null) {
            return;
        }
        for (String dir : path.split(File.pathSeparator)) {
            if (dir.trim().isEmpty()) {
                continue;
            }
            File carpeta = new File(dir.trim());
            if (new File(carpeta, "frmjapi.dll").isFile()) {
                File oci = new File(carpeta, "oci.dll");
                if (oci.isFile()) {
                    try {
                        System.load(oci.getAbsolutePath());
                    } catch (UnsatisfiedLinkError ex) {
                        LOG.log(Level.WARNING, "No se pudo precargar " + oci, ex);
                    }
                }
                return;
            }
        }
    }

    private static boolean conectarSiHayCredencial() throws ToolException {
        String userid = System.getenv(ENV_USERID);
        String origen = ENV_USERID;
        if (userid == null || userid.trim().isEmpty()) {
            // Sin variable de entorno se piden los datos: por consola si la hay, si no en una ventana.
            userid = pedirCredencial();
            origen = "los datos digitados";
        }
        if (userid == null) {
            System.err.println("AVISO: no se indicó credencial; se compila sin conexión a base de datos.");
            return false;
        }
        try {
            Jdapi.connectToDatabase(userid.trim());
        } catch (JdapiException ex) {
            // No incluir el mensaje de JDAPI: puede repetir la cadena de conexión.
            throw new ToolException("No se pudo conectar a la base de datos con " + origen
                    + ". No se modificó nada.");
        }
        return true;
    }

    /**
     * Pide usuario, clave y base. Devuelve usuario/clave@base, o null si no hay dónde preguntar
     * o la persona canceló. La clave no se guarda; el usuario y la base se recuerdan para la próxima vez.
     */
    private static String pedirCredencial() {
        java.util.prefs.Preferences prefs = java.util.prefs.Preferences.userNodeForPackage(ProgramUnitTool.class);
        String usuarioPrevio = prefs.get("usuario", "");
        String basePrevia = prefs.get("base", "");

        String usuario;
        char[] clave;
        String base;

        java.io.Console consola = System.console();
        if (consola != null) {
            consola.printf("Conexión a base de datos para compilar (Enter sin usuario = compilar sin conexión)%n");
            usuario = consola.readLine("Usuario%s: ", usuarioPrevio.isEmpty() ? "" : " [" + usuarioPrevio + "]");
            if (usuario == null || (usuario.trim().isEmpty() && usuarioPrevio.isEmpty())) {
                return null;
            }
            if (usuario.trim().isEmpty()) {
                usuario = usuarioPrevio;
            }
            clave = consola.readPassword("Clave: ");
            base = consola.readLine("Base%s: ", basePrevia.isEmpty() ? "" : " [" + basePrevia + "]");
            if (base == null || base.trim().isEmpty()) {
                base = basePrevia;
            }
        } else if (!java.awt.GraphicsEnvironment.isHeadless()) {
            javax.swing.JTextField campoUsuario = new javax.swing.JTextField(usuarioPrevio, 20);
            javax.swing.JPasswordField campoClave = new javax.swing.JPasswordField(20);
            javax.swing.JTextField campoBase = new javax.swing.JTextField(basePrevia, 20);
            javax.swing.JPanel panel = new javax.swing.JPanel(new java.awt.GridLayout(0, 2, 6, 6));
            panel.add(new javax.swing.JLabel("Usuario:"));
            panel.add(campoUsuario);
            panel.add(new javax.swing.JLabel("Clave:"));
            panel.add(campoClave);
            panel.add(new javax.swing.JLabel("Base de datos:"));
            panel.add(campoBase);
            javax.swing.JPanel contenido = new javax.swing.JPanel(new java.awt.BorderLayout(0, 10));
            contenido.add(new javax.swing.JLabel("<html>Conexión para compilar el módulo de Forms.<br>"
                    + "Cancelar = compilar sin conexión.</html>"), java.awt.BorderLayout.NORTH);
            contenido.add(panel, java.awt.BorderLayout.CENTER);

            javax.swing.JOptionPane opciones = new javax.swing.JOptionPane(contenido,
                    javax.swing.JOptionPane.QUESTION_MESSAGE, javax.swing.JOptionPane.OK_CANCEL_OPTION);
            javax.swing.JDialog dialogo = opciones.createDialog("Oracle Forms - conexión a base de datos");
            dialogo.setAlwaysOnTop(true);   // quien lanza el comando puede no tener la ventana al frente
            (usuarioPrevio.isEmpty() ? campoUsuario : campoClave).addAncestorListener(
                    new javax.swing.event.AncestorListener() {
                        @Override
                        public void ancestorAdded(javax.swing.event.AncestorEvent e) {
                            e.getComponent().requestFocusInWindow();
                        }

                        @Override
                        public void ancestorRemoved(javax.swing.event.AncestorEvent e) {
                        }

                        @Override
                        public void ancestorMoved(javax.swing.event.AncestorEvent e) {
                        }
                    });
            dialogo.setVisible(true);
            dialogo.dispose();
            if (!Integer.valueOf(javax.swing.JOptionPane.OK_OPTION).equals(opciones.getValue())) {
                return null;
            }
            usuario = campoUsuario.getText();
            clave = campoClave.getPassword();
            base = campoBase.getText();
        } else {
            return null;
        }

        usuario = usuario.trim();
        base = base == null ? "" : base.trim();
        if (usuario.isEmpty() || clave == null) {
            return null;
        }
        prefs.put("usuario", usuario);
        prefs.put("base", base);

        String claveTexto = new String(clave);
        java.util.Arrays.fill(clave, '\0');
        if (claveTexto.indexOf('@') >= 0 || claveTexto.indexOf('/') >= 0) {
            claveTexto = "\"" + claveTexto + "\"";
        }
        return usuario + "/" + claveTexto + (base.isEmpty() ? "" : "@" + base);
    }

    /**
     * compile_all() no dice qué falló. compile() sí deja el detalle (línea y mensaje) en un
     * archivo NOMBRE.err; con errores de PL/SQL no llega a generar el .fmx.
     */
    private static String detalleDeCompilacion(FormModule forma, Path ruta) {
        String base = ruta.getFileName().toString().replaceFirst("\\.[^.]+$", "");
        Set<Path> candidatos = new LinkedHashSet<>();
        for (Path dir : new Path[] {Paths.get("").toAbsolutePath(), ruta.getParent()}) {
            candidatos.add(dir.resolve(forma.getName() + ".err"));
            candidatos.add(dir.resolve(base + ".err"));
        }
        Set<Path> yaExistian = new LinkedHashSet<>();
        for (Path p : candidatos) {
            if (Files.exists(p)) {
                yaExistian.add(p);
            }
        }

        long inicio = System.currentTimeMillis();
        try {
            forma.compile();
        } catch (JdapiException ex) {
            // esperado: ya sabemos que no compila
        }

        for (Path p : candidatos) {
            try {
                if (Files.exists(p) && Files.getLastModifiedTime(p).toMillis() >= inicio - 2000) {
                    String detalle = new String(Files.readAllBytes(p), Charset.defaultCharset()).trim();
                    if (!yaExistian.contains(p)) {
                        Files.deleteIfExists(p);
                    }
                    return detalle;
                }
            } catch (IOException ex) {
                LOG.log(Level.WARNING, "No se pudo leer " + p, ex);
            }
        }
        return "(JDAPI no entregó el detalle del error)";
    }

    // ---------------------- Módulos y program units -------------------------

    private static Path rutaModulo(String modulo) throws ToolException {
        Path ruta = rutaLectura(modulo, ".fmb", ".pll", ".mmb", ".olb");
        if (esSoloLectura(ruta)) {
            throw new ToolException("Este comando no admite .mmb ni .olb, que solo se pueden leer con list, read y extraer: "
                    + ruta.getFileName());
        }
        return ruta;
    }

    private static Path rutaLectura(String modulo, String... extensiones) throws ToolException {
        Path ruta = Paths.get(modulo).toAbsolutePath().normalize();
        if (!Files.isRegularFile(ruta)) {
            throw new ToolException("No existe el módulo: " + ruta);
        }
        for (String e : extensiones) {
            if (tieneExtension(ruta, e)) {
                return ruta;
            }
        }
        throw new ToolException("El módulo debe ser " + String.join(", ", extensiones) + ": " + ruta.getFileName());
    }

    private static boolean tieneExtension(Path ruta, String extension) {
        return ruta.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(extension);
    }

    /** Menús y librerías de objetos: se pueden leer, pero no modificar. */
    private static boolean esSoloLectura(Path ruta) {
        return tieneExtension(ruta, ".mmb") || tieneExtension(ruta, ".olb");
    }

    private static List<ModuleCode.Pieza> piezas(JdapiModule m) {
        return m instanceof MenuModule ? ModuleCode.deMenu((MenuModule) m) : ModuleCode.deLibreria((ObjectLibrary) m);
    }

    private static boolean esForma(Path ruta) {
        return tieneExtension(ruta, ".fmb");
    }

    private static JdapiModule abrir(Path ruta) throws ToolException {
        try {
            if (tieneExtension(ruta, ".mmb")) {
                return MenuModule.open(ruta.toString());
            }
            if (tieneExtension(ruta, ".olb")) {
                return ObjectLibrary.open(ruta.toString());
            }
            return esForma(ruta) ? FormModule.open(ruta.toString()) : PlsqlModule.open(ruta.toString());
        } catch (JdapiException ex) {
            throw new ToolException("No se pudo abrir " + ruta + ": " + ex.getMessage()
                    + ". Revise que las librerías adjuntas y las formas de referencia estén en FORMS_PATH."
                    + AYUDA_DEPENDENCIAS);
        }
    }

    private static void destruir(JdapiModule m) {
        try {
            m.destroy();
        } catch (Exception ex) {
            LOG.log(Level.WARNING, "Error liberando el módulo", ex);
        }
    }

    private static List<ProgramUnit> programUnits(JdapiModule m) {
        JdapiIterator it = (m instanceof FormModule)
                ? ((FormModule) m).getProgramUnits()
                : ((PlsqlModule) m).getProgramUnits();
        List<ProgramUnit> lista = new ArrayList<>();
        while (it != null && it.hasNext()) {
            lista.add((ProgramUnit) it.next());
        }
        return lista;
    }

    /** Busca por nombre (sin distinguir mayúsculas) y, si se indica, por tipo. */
    private static List<ProgramUnit> buscar(JdapiModule m, String nombre, Integer tipo) {
        List<ProgramUnit> encontrados = new ArrayList<>();
        for (ProgramUnit pu : programUnits(m)) {
            if (pu.getName().equalsIgnoreCase(nombre) && (tipo == null || pu.getProgramUnitType() == tipo)) {
                encontrados.add(pu);
            }
        }
        return encontrados;
    }

    private static String describir(List<ProgramUnit> pus) {
        StringBuilder sb = new StringBuilder();
        for (ProgramUnit pu : pus) {
            if (sb.length() > 0) {
                sb.append(", ");
            }
            sb.append(nombreTipo(pu.getProgramUnitType()));
        }
        return sb.toString();
    }

    // ---------------------- Tipos -------------------------

    static String nombreTipo(int tipo) {
        if (tipo == JdapiTypes.PGTY_PROCEDURE_CTID) return "PROCEDURE";
        if (tipo == JdapiTypes.PGTY_FUNCTION_CTID) return "FUNCTION";
        if (tipo == JdapiTypes.PGTY_PACKAGESPEC_CTID) return "SPEC";
        if (tipo == JdapiTypes.PGTY_PACKAGEBODY_CTID) return "BODY";
        return "TIPO_" + tipo;
    }

    private static int tipoDesdeNombre(String nombre) throws ToolException {
        switch (nombre.toUpperCase(Locale.ROOT)) {
            case "PROCEDURE": return JdapiTypes.PGTY_PROCEDURE_CTID;
            case "FUNCTION": return JdapiTypes.PGTY_FUNCTION_CTID;
            case "SPEC": return JdapiTypes.PGTY_PACKAGESPEC_CTID;
            case "BODY": return JdapiTypes.PGTY_PACKAGEBODY_CTID;
            default: throw new ToolException("Tipo desconocido: " + nombre + ". Use PROCEDURE, FUNCTION, SPEC o BODY.");
        }
    }

    private static int tipoDesdeEncabezado(String palabra) {
        String p = palabra.toUpperCase(Locale.ROOT).replaceAll("\\s+", " ");
        if (p.equals("PROCEDURE")) return JdapiTypes.PGTY_PROCEDURE_CTID;
        if (p.equals("FUNCTION")) return JdapiTypes.PGTY_FUNCTION_CTID;
        if (p.equals("PACKAGE BODY")) return JdapiTypes.PGTY_PACKAGEBODY_CTID;
        return JdapiTypes.PGTY_PACKAGESPEC_CTID;
    }

    // ---------------------- Texto -------------------------

    /** Lee el .sql en UTF-8, sin BOM y con fin de línea \n, que es como Forms guarda el código. */
    private static String leerFuente(Path fuente) throws IOException {
        String texto = new String(Files.readAllBytes(fuente), StandardCharsets.UTF_8);
        if (!texto.isEmpty() && texto.charAt(0) == '﻿') {
            texto = texto.substring(1);
        }
        return texto.replace("\r\n", "\n").replace('\r', '\n');
    }

    /** Devuelve el texto a partir del primer carácter que no es espacio ni comentario. */
    static String saltarComentarios(String s) {
        int i = 0;
        while (i < s.length()) {
            if (Character.isWhitespace(s.charAt(i))) {
                i++;
            } else if (s.startsWith("--", i)) {
                int fin = s.indexOf('\n', i);
                i = fin < 0 ? s.length() : fin + 1;
            } else if (s.startsWith("/*", i)) {
                int fin = s.indexOf("*/", i + 2);
                i = fin < 0 ? s.length() : fin + 2;
            } else {
                break;
            }
        }
        return s.substring(i);
    }

    private static PrintStream salidaUtf8() {
        try {
            return new PrintStream(new FileOutputStream(FileDescriptor.out), false, "UTF-8");
        } catch (java.io.UnsupportedEncodingException ex) {
            return System.out;
        }
    }
}

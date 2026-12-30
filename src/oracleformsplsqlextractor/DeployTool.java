package oracleformsplsqlextractor;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

/**
 * Comando deploy: sube un módulo de Forms al servidor Linux, lo compila allá en una carpeta de
 * compilación y, solo si compiló, copia el ejecutable a las carpetas destino.
 *
 * <pre>
 *   deploy &lt;módulo&gt;                         busca dónde está hoy el ejecutable y pregunta
 *                                           carpeta por carpeta (s/n) si se despliega ahí
 *   deploy &lt;módulo&gt; &lt;carpeta&gt; [carpeta...]   despliega en las carpetas indicadas, sin preguntar
 * </pre>
 *
 * La conexión usa un sitio guardado de WinSCP (variable FORMS_DEPLOY_SITE), así que esta
 * herramienta nunca maneja la clave del servidor. La carpeta de compilación del servidor se
 * indica en FORMS_DEPLOY_DIR y debe contener los scripts compilaf.sh (formas), compilal.sh
 * (librerías) y compilam.sh (menús), que reciben el nombre del archivo. La búsqueda de
 * ubicaciones se hace bajo FORMS_DEPLOY_ROOT o, si no está definida, bajo la carpeta que
 * contiene a la de compilación.
 *
 * Reglas:
 * <ul>
 *   <li>Si la compilación falla, ninguna carpeta destino se toca y se muestra el error.</li>
 *   <li>Antes de reemplazar un archivo se guarda copia en respaldo/&lt;fecha&gt;/ dentro de la
 *       carpeta de compilación.</li>
 *   <li>En librerías también se copia el .pll a cada destino, porque ahí conviven fuente
 *       y ejecutable.</li>
 * </ul>
 */
final class DeployTool {

    static final String ENV_SITE = "FORMS_DEPLOY_SITE";
    static final String ENV_DIR = "FORMS_DEPLOY_DIR";
    static final String ENV_ROOT = "FORMS_DEPLOY_ROOT";
    static final String ENV_WINSCP = "WINSCP_COM";

    // Los nombres van dentro de una orden de shell remota: solo se aceptan caracteres inofensivos.
    private static final Pattern DIR_OK = Pattern.compile("/[A-Za-z0-9_./-]+");
    private static final Pattern FILE_OK = Pattern.compile("[A-Za-z0-9_][A-Za-z0-9_.-]*");
    private static final Pattern SITE_OK = Pattern.compile("[A-Za-z0-9_ ./@-]+");

    private static final String COMPILO = "DEPLOY_COMPILED";
    private static final String FALLO = "DEPLOY_FAIL";
    private static final String HECHO = "DEPLOY_DEST ";
    private static final String UBICACION = "DEPLOY_LOC ";
    private static final String FIN = "DEPLOY_END";

    private DeployTool() {
    }

    private static final class DeployException extends Exception {
        DeployException(String message) {
            super(message);
        }
    }

    /** Dónde está hoy un ejecutable en el servidor. */
    private static final class Ubicacion {
        final String carpeta;
        final String detalle;   // tamaño y fecha, para ayudar a decidir

        Ubicacion(String carpeta, String detalle) {
            this.carpeta = carpeta;
            this.detalle = detalle;
        }
    }

    /** Devuelve el código de salida: 0 éxito, 1 error, 2 uso incorrecto. */
    static int run(String[] args) {
        if (args.length < 2) {
            System.err.println("Uso: deploy <módulo> [carpeta_destino ...]   (requiere " + ENV_SITE + " y " + ENV_DIR + ")");
            return 2;
        }
        try {
            deploy(args[1], Arrays.asList(args).subList(2, args.length));
            return 0;
        } catch (DeployException ex) {
            System.err.println("ERROR: " + ex.getMessage());
            return 1;
        } catch (IOException ex) {
            System.err.println("ERROR: " + ex);
            return 1;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            System.err.println("ERROR: se interrumpió el despliegue.");
            return 1;
        }
    }

    private static void deploy(String modulo, List<String> destinosArg)
            throws DeployException, IOException, InterruptedException {
        Path local = Paths.get(modulo).toAbsolutePath().normalize();
        if (!Files.isRegularFile(local)) {
            throw new DeployException("No existe el módulo: " + local);
        }
        String archivo = local.getFileName().toString();
        if (!FILE_OK.matcher(archivo).matches() || archivo.lastIndexOf('.') <= 0) {
            throw new DeployException("Nombre de archivo no admitido para desplegar: " + archivo);
        }
        String base = archivo.substring(0, archivo.lastIndexOf('.'));
        String ext = archivo.substring(archivo.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        String script;
        String extSalida;
        switch (ext) {
            case "fmb": script = "compilaf.sh"; extSalida = "fmx"; break;
            case "pll": script = "compilal.sh"; extSalida = "plx"; break;
            case "mmb": script = "compilam.sh"; extSalida = "mmx"; break;
            default: throw new DeployException("Solo se despliegan .fmb, .pll y .mmb: " + archivo);
        }
        String salida = base + "." + extSalida;

        String sitio = requerida(ENV_SITE, "el nombre del sitio guardado en WinSCP");
        String dirCompilar = sinBarraFinal(requerida(ENV_DIR, "la carpeta de compilación en el servidor"));
        if (!SITE_OK.matcher(sitio).matches()) {
            throw new DeployException("Nombre de sitio de WinSCP no admitido: " + sitio);
        }
        validarDir(dirCompilar, ENV_DIR);

        List<String> destinos = new ArrayList<>();
        if (destinosArg.isEmpty()) {
            // Sin carpetas: buscar dónde está hoy el ejecutable y que la persona confirme una por una.
            String raiz = System.getenv(ENV_ROOT);
            raiz = raiz == null || raiz.trim().isEmpty()
                    ? dirCompilar.substring(0, Math.max(1, dirCompilar.lastIndexOf('/')))
                    : sinBarraFinal(raiz);
            validarDir(raiz, ENV_ROOT);
            List<Ubicacion> ubicaciones = buscarUbicaciones(sitio, raiz, dirCompilar, salida);
            if (ubicaciones.isEmpty()) {
                throw new DeployException("No se encontró " + salida + " bajo " + raiz
                        + ". Si es un módulo nuevo, indique la carpeta destino.");
            }
            destinos = confirmarDestinos(salida, ubicaciones);
            if (destinos.isEmpty()) {
                System.err.println("No se eligió ninguna carpeta; no se subió ni compiló nada.");
                return;
            }
        } else {
            for (String d : destinosArg) {
                String destino = sinBarraFinal(d);
                validarDir(destino, "carpeta destino");
                if (!destinos.contains(destino)) {
                    destinos.add(destino);
                }
            }
        }
        for (String destino : destinos) {
            if (destino.equals(dirCompilar)) {
                throw new DeployException("La carpeta destino no puede ser la misma carpeta de compilación.");
            }
        }

        String fecha = new SimpleDateFormat("yyyyMMdd_HHmmss").format(new Date());

        // Una sola orden remota: verifica destinos, compila y, solo si quedó el ejecutable, respalda y copia.
        StringBuilder remota = new StringBuilder("( ");
        for (String d : destinos) {
            remota.append("if [ ! -d ").append(d).append(" ] ; then echo ").append(FALLO)
                    .append(" ; echo No existe la carpeta destino ").append(d).append(" en el servidor ; exit 1 ; fi ; ");
        }
        remota.append("cd ").append(dirCompilar).append(" && rm -f ").append(salida).append(" ").append(base)
                .append(".err && bash -lc \"sh ").append(script).append(" ").append(archivo).append("\" > ")
                .append(base).append(".log 2>&1 ; cd ").append(dirCompilar).append(" && if [ -s ").append(salida)
                .append(" ] ; then echo ").append(COMPILO).append(" ; ");
        for (String d : destinos) {
            String respaldo = "respaldo/" + fecha + "/" + d.substring(1).replace('/', '_');
            remota.append("mkdir -p ").append(respaldo)
                    .append(" && if [ -f ").append(d).append("/").append(salida).append(" ] ; then cp -p ")
                    .append(d).append("/").append(salida).append(" ").append(respaldo).append("/ ; fi && ");
            if (ext.equals("pll")) {
                // En librerías el .pll también vive en la carpeta destino.
                remota.append("if [ -f ").append(d).append("/").append(archivo).append(" ] ; then cp -p ")
                        .append(d).append("/").append(archivo).append(" ").append(respaldo).append("/ ; fi && cp -p ")
                        .append(archivo).append(" ").append(d).append("/ && ");
            }
            // Copiar con otro nombre y renombrar: el reemplazo del ejecutable en uso es instantáneo.
            remota.append("cp -p ").append(salida).append(" ").append(d).append("/.").append(salida).append(".tmp && mv -f ")
                    .append(d).append("/.").append(salida).append(".tmp ").append(d).append("/").append(salida)
                    .append(" && echo ").append(HECHO).append(d).append(" ; ");
        }
        remota.append("rm -f ").append(salida).append(" ; else echo ").append(FALLO).append(" ; if [ -s ").append(base)
                .append(".err ] ; then cat ").append(base).append(".err ; else tail -40 ").append(base)
                .append(".log ; fi ; fi ) 2>&1 | sed -e \"s#userid=[^ ]*#userid=***#g\"");

        List<String> guion = new ArrayList<>();
        guion.add("option batch abort");
        guion.add("option confirm off");
        guion.add("option transfer binary");
        guion.add("open \"" + sitio + "\"");
        // Ruta local absoluta: sin ella WinSCP usa la carpeta local guardada en el sitio.
        guion.add("put \"" + local + "\" " + dirCompilar + "/");
        guion.add("call " + remota);
        guion.add("exit");

        System.err.println("Subiendo " + archivo + " a " + sitio + ":" + dirCompilar + " y compilando con " + script + "...");
        List<String> lineas = ejecutarWinScp(guion);

        if (lineas.contains(COMPILO)) {
            List<String> pendientes = new ArrayList<>(destinos);
            for (String l : lineas) {
                if (l.startsWith(HECHO)) {
                    pendientes.remove(l.substring(HECHO.length()).trim());
                }
            }
            for (String d : destinos) {
                if (!pendientes.contains(d)) {
                    System.err.println("Desplegado: " + salida + " quedó en " + d + "."
                            + (ext.equals("pll") ? " También se copió " + archivo + "." : ""));
                }
            }
            if (!pendientes.isEmpty()) {
                throw new DeployException(salida + " compiló, pero NO se pudo copiar a: " + String.join(", ", pendientes)
                        + "." + System.lineSeparator() + despuesDe(lineas, COMPILO));
            }
            System.err.println("Respaldo de lo anterior en " + dirCompilar + "/respaldo/" + fecha + ".");
            return;
        }
        if (lineas.contains(FALLO)) {
            throw new DeployException("El despliegue se detuvo en el servidor antes de copiar;"
                    + " no se modificó ninguna carpeta destino."
                    + System.lineSeparator() + despuesDe(lineas, FALLO));
        }
        throw new DeployException("El despliegue no terminó; revise la conexión y las carpetas. Salida de WinSCP:"
                + System.lineSeparator() + String.join(System.lineSeparator(), lineas));
    }

    /** Busca en el servidor las carpetas donde ya existe el ejecutable (nombre exacto). */
    private static List<Ubicacion> buscarUbicaciones(String sitio, String raiz, String dirCompilar, String salida)
            throws DeployException, IOException, InterruptedException {
        String remota = "( find " + raiz + " -type f -name " + salida + " -not -path \"" + dirCompilar
                + "/*\" 2>/dev/null | sort | while read f ; do echo " + UBICACION
                + "$(ls -l --time-style=long-iso \"$f\") ; done ; echo " + FIN + " ) 2>&1";
        List<String> guion = new ArrayList<>();
        guion.add("option batch abort");
        guion.add("option confirm off");
        guion.add("open \"" + sitio + "\"");
        guion.add("call " + remota);
        guion.add("exit");

        System.err.println("Buscando " + salida + " en " + sitio + ":" + raiz + "...");
        List<String> lineas = ejecutarWinScp(guion);
        if (!lineas.contains(FIN)) {
            throw new DeployException("No se pudo buscar en el servidor. Salida de WinSCP:"
                    + System.lineSeparator() + String.join(System.lineSeparator(), lineas));
        }
        List<Ubicacion> ubicaciones = new ArrayList<>();
        for (String l : lineas) {
            if (!l.startsWith(UBICACION)) {
                continue;
            }
            // permisos enlaces dueño grupo tamaño fecha hora ruta
            String[] t = l.substring(UBICACION.length()).trim().split("\\s+", 8);
            if (t.length < 8 || !t[7].endsWith("/" + salida)) {
                continue;
            }
            String carpeta = t[7].substring(0, t[7].length() - salida.length() - 1);
            if (!DIR_OK.matcher(carpeta).matches() || carpeta.contains("..")) {
                System.err.println("Se omite " + carpeta + " (la ruta tiene espacios u otros caracteres no admitidos).");
                continue;
            }
            ubicaciones.add(new Ubicacion(carpeta, t[4] + " bytes, " + t[5] + " " + t[6]));
        }
        return ubicaciones;
    }

    /**
     * Pregunta carpeta por carpeta si se despliega ahí: por consola (s/n) si la hay, o en una
     * ventana con casillas si no. Nada viene marcado: desplegar siempre es una decisión explícita.
     */
    private static List<String> confirmarDestinos(String salida, List<Ubicacion> ubicaciones) throws DeployException {
        List<String> elegidos = new ArrayList<>();
        java.io.Console consola = System.console();
        if (consola != null) {
            consola.printf("%s está hoy en %d carpeta(s):%n", salida, ubicaciones.size());
            for (Ubicacion u : ubicaciones) {
                String r = consola.readLine("  %s  (%s)  ¿desplegar aquí? (s/n): ", u.carpeta, u.detalle);
                if (r != null && r.trim().toLowerCase(Locale.ROOT).startsWith("s")) {
                    elegidos.add(u.carpeta);
                }
            }
            return elegidos;
        }
        if (java.awt.GraphicsEnvironment.isHeadless()) {
            StringBuilder sb = new StringBuilder();
            for (Ubicacion u : ubicaciones) {
                sb.append(System.lineSeparator()).append("  ").append(u.carpeta).append("  (").append(u.detalle).append(")");
            }
            throw new DeployException("No hay consola ni ventana para confirmar. " + salida + " está en:" + sb
                    + System.lineSeparator() + "Indique las carpetas destino en el comando.");
        }
        javax.swing.JPanel panel = new javax.swing.JPanel();
        panel.setLayout(new javax.swing.BoxLayout(panel, javax.swing.BoxLayout.Y_AXIS));
        panel.add(new javax.swing.JLabel("<html>" + salida + " está hoy en estas carpetas del servidor.<br>"
                + "Marque en cuáles se debe desplegar la versión nueva:<br>&nbsp;</html>"));
        List<javax.swing.JCheckBox> casillas = new ArrayList<>();
        for (Ubicacion u : ubicaciones) {
            javax.swing.JCheckBox c = new javax.swing.JCheckBox(u.carpeta + "   (" + u.detalle + ")");
            casillas.add(c);
            panel.add(c);
        }
        javax.swing.JOptionPane opciones = new javax.swing.JOptionPane(panel,
                javax.swing.JOptionPane.QUESTION_MESSAGE, javax.swing.JOptionPane.OK_CANCEL_OPTION);
        javax.swing.JDialog dialogo = opciones.createDialog("Oracle Forms - desplegar " + salida);
        dialogo.setAlwaysOnTop(true);
        dialogo.setVisible(true);
        dialogo.dispose();
        if (Integer.valueOf(javax.swing.JOptionPane.OK_OPTION).equals(opciones.getValue())) {
            for (int i = 0; i < casillas.size(); i++) {
                if (casillas.get(i).isSelected()) {
                    elegidos.add(ubicaciones.get(i).carpeta);
                }
            }
        }
        return elegidos;
    }

    private static String despuesDe(List<String> lineas, String marca) {
        StringBuilder sb = new StringBuilder();
        for (String l : lineas.subList(lineas.indexOf(marca) + 1, lineas.size())) {
            if (!l.startsWith(HECHO)) {
                sb.append(l).append(System.lineSeparator());
            }
        }
        return sb.toString().trim();
    }

    private static String requerida(String variable, String descripcion) throws DeployException {
        String v = System.getenv(variable);
        if (v == null || v.trim().isEmpty()) {
            throw new DeployException("Defina la variable de entorno " + variable + " con " + descripcion + ".");
        }
        return v.trim();
    }

    private static String sinBarraFinal(String dir) {
        String d = dir.trim();
        while (d.length() > 1 && d.endsWith("/")) {
            d = d.substring(0, d.length() - 1);
        }
        return d;
    }

    private static void validarDir(String dir, String nombre) throws DeployException {
        if (!DIR_OK.matcher(dir).matches() || dir.contains("..") || dir.equals("/")) {
            throw new DeployException("Ruta no admitida en " + nombre + ": " + dir
                    + ". Debe ser absoluta y usar solo letras, dígitos, _ - . y /");
        }
    }

    /** Ejecuta WinSCP.com con el guion y devuelve su salida línea por línea. */
    private static List<String> ejecutarWinScp(List<String> guion)
            throws DeployException, IOException, InterruptedException {
        Path archivoGuion = Files.createTempFile("deploy_", ".winscp");
        Path archivoSalida = Files.createTempFile("deploy_", ".out");
        try {
            Files.write(archivoGuion, guion, StandardCharsets.UTF_8);
            ProcessBuilder pb = new ProcessBuilder(winScp(), "/script=" + archivoGuion, "/timeout=600");
            pb.redirectErrorStream(true);
            pb.redirectOutput(archivoSalida.toFile());
            Process p;
            try {
                p = pb.start();
            } catch (IOException ex) {
                throw new DeployException("No se pudo ejecutar WinSCP.com. Instálelo o indique su ruta en "
                        + ENV_WINSCP + ".");
            }
            p.getOutputStream().close();
            if (!p.waitFor(20, TimeUnit.MINUTES)) {
                p.destroyForcibly();
                throw new DeployException("WinSCP no terminó en 20 minutos; se canceló.");
            }
            List<String> lineas = new ArrayList<>();
            // WinSCP.com escribe en UTF-8 cuando su salida está redirigida.
            for (String l : new String(Files.readAllBytes(archivoSalida), StandardCharsets.UTF_8).split("\\r?\\n")) {
                lineas.add(l.trim());
            }
            return lineas;
        } finally {
            Files.deleteIfExists(archivoGuion);
            Files.deleteIfExists(archivoSalida);
        }
    }

    private static String winScp() {
        String indicado = System.getenv(ENV_WINSCP);
        if (indicado != null && !indicado.trim().isEmpty()) {
            return indicado.trim();
        }
        for (String raiz : new String[] {System.getenv("ProgramFiles(x86)"), System.getenv("ProgramFiles"),
            System.getenv("LOCALAPPDATA") == null ? null : System.getenv("LOCALAPPDATA") + File.separator + "Programs"}) {
            if (raiz != null) {
                File f = new File(raiz, "WinSCP" + File.separator + "WinSCP.com");
                if (f.isFile()) {
                    return f.getAbsolutePath();
                }
            }
        }
        return "WinSCP.com";
    }
}

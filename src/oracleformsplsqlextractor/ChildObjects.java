package oracleformsplsqlextractor;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;
import oracle.forms.jdapi.JdapiIterator;
import oracle.forms.jdapi.JdapiMetaObject;
import oracle.forms.jdapi.JdapiMetaProperty;
import oracle.forms.jdapi.JdapiMetadata;
import oracle.forms.jdapi.JdapiModule;
import oracle.forms.jdapi.JdapiObject;
import oracle.forms.jdapi.MenuItem;
import oracle.forms.jdapi.ObjectGroupChild;
import oracle.forms.jdapi.ObjectLibrary;
import oracle.forms.jdapi.ObjectLibraryTab;
import oracle.forms.jdapi.Trigger;

/**
 * Recorre los objetos hijos de cualquier objeto de Forms con los metadatos de JDAPI y exporta los
 * que la extracción principal no escribe por su cuenta: relaciones, radio buttons, pestañas y
 * gráficos de canvas, columnas de LOV y de record groups, triggers de clases de propiedades y de
 * eventos, items de menú, editores, reportes...
 *
 * Al depender de los metadatos, incluye también las clases que agregue otra versión de Forms.
 */
final class ChildObjects {

    private static final Logger LOG = Logger.getLogger(ChildObjects.class.getName());

    /** Tope de niveles, por si dos objetos se contienen entre sí. */
    private static final int MAX_NIVELES = 12;

    /** Clases de hijos que OracleFormsPLSQLExtractor ya escribe, según la clase del padre. */
    private static final Map<String, Set<String>> YA_EXPORTADOS = new HashMap<>();
    static {
        YA_EXPORTADOS.put("FormModule", conjunto("Trigger", "Alert", "AttachedLibrary", "Canvas", "LOV",
                "ObjectGroup", "ModuleParameter", "ProgramUnit", "Menu", "PropertyClass", "RecordGroup",
                "VisualAttribute", "Window", "Block"));
        YA_EXPORTADOS.put("PlsqlModule", conjunto("ProgramUnit"));
        YA_EXPORTADOS.put("Block", conjunto("Item", "Trigger"));
        YA_EXPORTADOS.put("Item", conjunto("Trigger"));
    }

    private static final Map<Class<?>, List<JdapiMetaProperty>> METADATOS = new HashMap<>();
    private static final Set<String> AVISADAS = new HashSet<>();

    private ChildObjects() {
    }

    private static Set<String> conjunto(String... clases) {
        return new HashSet<>(Arrays.asList(clases));
    }

    static String clase(JdapiObject obj) {
        return obj.getClass().getSimpleName();
    }

    /**
     * Hijos directos agrupados por clase, en el orden de JDAPI. Un grupo de objetos solo contiene
     * referencias; en una librería de objetos (.olb) se devuelve el objeto real de cada una, que no
     * aparece en ningún otro lugar del módulo. En una forma, ese objeto ya se recorre por su cuenta.
     */
    static Map<String, List<JdapiObject>> hijosPorClase(JdapiObject padre) {
        Map<String, List<JdapiObject>> grupos = new LinkedHashMap<>();
        for (JdapiMetaProperty meta : metadatos(padre.getClass())) {
            List<JdapiObject> hijos = new ArrayList<>();
            try {
                JdapiIterator it = padre.getChildObjectProperty(meta.getPropertyId());
                while (it != null && it.hasNext()) {
                    Object hijo = it.next();
                    if (hijo instanceof JdapiObject) {
                        hijos.add(objetoReal((JdapiObject) hijo));
                    }
                }
            } catch (RuntimeException ex) {
                // Hay listas que no aplican a todos los objetos (p. ej. radio buttons en un botón).
                // Se avisa una vez por clase y no una por objeto, para no llenar el log.
                String cual = clase(padre) + "." + meta.getPropertyName();
                if (AVISADAS.add(cual)) {
                    LOG.log(Level.WARNING, "No se pudo leer {0} en {1}; no se repite este aviso para otros objetos: {2}",
                            new Object[] {cual, padre.getName(), ex.toString()});
                }
            }
            for (JdapiObject hijo : hijos) {
                grupos.computeIfAbsent(clase(hijo), c -> new ArrayList<>()).add(hijo);
            }
        }
        return grupos;
    }

    private static JdapiObject objetoReal(JdapiObject hijo) {
        if (hijo instanceof ObjectGroupChild && hijo.getModule() instanceof ObjectLibrary) {
            JdapiObject real = ((ObjectGroupChild) hijo).getObjectGroupChildRealObject();
            if (real != null) {
                return real;
            }
        }
        return hijo;
    }

    private static List<JdapiMetaProperty> metadatos(Class<?> clase) {
        List<JdapiMetaProperty> lista = METADATOS.get(clase);
        if (lista == null) {
            lista = new ArrayList<>();
            JdapiMetaObject meta = JdapiMetadata.getJdapiMetaObject(clase);
            JdapiIterator it = meta == null ? null : meta.getChildObjectMetaProperties();
            while (it != null && it.hasNext()) {
                JdapiMetaProperty p = (JdapiMetaProperty) it.next();
                if (p != null && p.allowGet()) {
                    lista.add(p);
                }
            }
            METADATOS.put(clase, lista);
        }
        return lista;
    }

    /** Escribe en la carpeta los hijos, de cualquier nivel, que la extracción principal no escribe. */
    static void exportar(JdapiModule modulo, Path carpeta) throws IOException {
        exportarHijos(modulo, modulo.getName(), carpeta, 0);
    }

    /** Escribe las propiedades de los hijos de un menú .mmb, sin el código. */
    static void exportarPropiedades(JdapiModule modulo, Path carpeta) throws IOException {
        for (Map.Entry<String, List<JdapiObject>> grupo : hijosPorClase(modulo).entrySet()) {
            StringBuilder sb = new StringBuilder();
            for (JdapiObject hijo : grupo.getValue()) {
                agregar(hijo, nombre(hijo), nombre(hijo), null, sb, 1);
            }
            FileHelper.writeStringToFile(carpeta.resolve(
                    archivo(modulo.getName() + "." + clase(modulo) + "." + grupo.getKey() + ".props")), sb.toString());
        }
    }

    /**
     * Escribe las propiedades de los objetos de una librería .olb, con un archivo por objeto, y qué objetos
     * tiene cada pestaña. El código lo escribe quien llama, con ModuleCode.
     */
    static void exportarLibreria(ObjectLibrary libreria, Path carpeta) throws IOException {
        Set<String> usados = new HashSet<>();
        for (JdapiIterator it = libreria.getObjectLibraryObjects(); it != null && it.hasNext();) {
            JdapiObject obj = (JdapiObject) it.next();
            StringBuilder sb = new StringBuilder();
            agregar(obj, nombre(obj), nombre(obj), null, sb, 0);
            String base = archivo(nombre(obj) + "." + clase(obj));
            String candidato = base;
            for (int n = 2; !usados.add(candidato.toLowerCase(Locale.ROOT)); n++) {
                candidato = base + "_" + n;
            }
            FileHelper.writeStringToFile(carpeta.resolve(candidato + ".props"), sb.toString());
        }

        String nl = System.lineSeparator();
        StringBuilder pestanas = new StringBuilder();
        for (JdapiIterator it = libreria.getObjectLibraryTabs(); it != null && it.hasNext();) {
            ObjectLibraryTab pestana = (ObjectLibraryTab) it.next();
            pestanas.append("[").append(nombre(pestana)).append("]").append(nl)
                    .append(PropertyReader.readPropertiesToString(pestana)).append(nl);
            for (JdapiIterator objetos = pestana.getTabObjects(); objetos != null && objetos.hasNext();) {
                JdapiObject obj = (JdapiObject) objetos.next();
                pestanas.append("  ").append(clase(obj)).append(" ").append(nombre(obj)).append(nl);
            }
        }
        FileHelper.writeStringToFile(
                carpeta.resolve(archivo(libreria.getName() + ".ObjectLibrary.ObjectLibraryTab.props")), pestanas.toString());
    }

    private static void exportarHijos(JdapiObject padre, String ruta, Path carpeta, int nivel) throws IOException {
        if (nivel >= MAX_NIVELES) {
            LOG.warning("Demasiados niveles de objetos en " + ruta + "; no se exportan los siguientes.");
            return;
        }
        Set<String> exportados = YA_EXPORTADOS.getOrDefault(clase(padre), Collections.<String>emptySet());
        for (Map.Entry<String, List<JdapiObject>> grupo : hijosPorClase(padre).entrySet()) {
            if (exportados.contains(grupo.getKey())) {
                for (JdapiObject hijo : grupo.getValue()) {
                    if (!(hijo instanceof Trigger)) {
                        exportarHijos(hijo, rutaHijo(ruta, hijo, nivel), carpeta, nivel + 1);
                    }
                }
                continue;
            }
            StringBuilder sb = new StringBuilder();
            for (JdapiObject hijo : grupo.getValue()) {
                exportarCodigo(padre, hijo, ruta, carpeta);
                agregar(hijo, nombre(hijo), rutaHijo(ruta, hijo, nivel), carpeta, sb, nivel + 1);
            }
            FileHelper.writeStringToFile(
                    carpeta.resolve(archivo(ruta + "." + clase(padre) + "." + grupo.getKey() + ".props")), sb.toString());
        }
    }

    /** Los nombres de archivo no llevan el del módulo, que ya es el de la carpeta. */
    private static String rutaHijo(String ruta, JdapiObject hijo, int nivel) {
        return nivel == 0 ? nombre(hijo) : ruta + "-" + nombre(hijo);
    }

    /**
     * Agrega las propiedades del objeto y, debajo, las de sus propios hijos; su código va a archivos .sql.
     * Con carpeta null no escribe el código.
     */
    private static void agregar(JdapiObject obj, String titulo, String ruta, Path carpeta, StringBuilder sb, int nivel)
            throws IOException {
        String nl = System.lineSeparator();
        sb.append("[").append(titulo).append("]").append(nl)
                .append(PropertyReader.readPropertiesToString(obj)).append(nl);
        if (nivel >= MAX_NIVELES) {
            LOG.warning("Demasiados niveles de objetos en " + titulo + "; no se exportan los siguientes.");
            return;
        }
        for (Map.Entry<String, List<JdapiObject>> grupo : hijosPorClase(obj).entrySet()) {
            for (JdapiObject hijo : grupo.getValue()) {
                if (carpeta != null) {
                    exportarCodigo(obj, hijo, ruta, carpeta);
                }
                agregar(hijo, titulo + " / " + grupo.getKey() + " " + nombre(hijo), rutaHijo(ruta, hijo, nivel),
                        carpeta, sb, nivel + 1);
            }
        }
    }

    private static void exportarCodigo(JdapiObject padre, JdapiObject hijo, String ruta, Path carpeta)
            throws IOException {
        String codigo;
        String archivo;
        if (hijo instanceof Trigger) {
            codigo = ((Trigger) hijo).getTriggerText();
            // La clase del padre evita confundirlo con el trigger de un bloque del mismo nombre.
            archivo = ruta + "." + clase(padre) + "_TRIGGER_" + nombre(hijo) + ".sql";
        } else if (hijo instanceof MenuItem) {
            codigo = ((MenuItem) hijo).getMenuItemCode();
            archivo = ruta + "-" + nombre(hijo) + ".MenuItem.sql";
            if (codigo == null || codigo.trim().isEmpty()) {
                return;   // la mayoría de los items de menú no tienen código
            }
        } else {
            return;
        }
        FileHelper.writeStringToFile(carpeta.resolve(archivo(archivo)), SQLFormatter.canonical(codigo));
    }

    private static String nombre(JdapiObject obj) {
        String n = obj.getName();
        return n == null || n.trim().isEmpty() ? "SIN_NOMBRE" : n.trim();
    }

    /** Cambia los caracteres que Windows no admite en un nombre de archivo. */
    static String archivo(String nombre) {
        return nombre.replaceAll("[\\\\/:*?\"<>|\\x00-\\x1f]", "_");
    }
}

package oracleformsplsqlextractor;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.xml.stream.XMLOutputFactory;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamWriter;
import oracle.forms.jdapi.*;

/**
 * Exporta módulos de Oracle Forms (.pll, .fmb, .mmb y .olb) a XML usando JDAPI.
 *
 * El convertidor oficial (Forms2XML / frmf2xml) no soporta librerías .pll,
 * por eso el XML se construye recorriendo el modelo de objetos de JDAPI.
 *
 * Estructura generada (ejemplo para .pll):
 * <pre>
 * &lt;Module type="PLL" name="MI_LIB" file="MI_LIB.pll"&gt;
 *   &lt;Properties&gt;&lt;Property name="..." description="..."&gt;valor&lt;/Property&gt;...&lt;/Properties&gt;
 *   &lt;AttachedLibrary name="..."&gt;...&lt;/AttachedLibrary&gt;
 *   &lt;ProgramUnit name="..."&gt;
 *     &lt;Properties&gt;...&lt;/Properties&gt;
 *     &lt;Text&gt;&lt;![CDATA[ ...código PL/SQL... ]]&gt;&lt;/Text&gt;
 *   &lt;/ProgramUnit&gt;
 * &lt;/Module&gt;
 * </pre>
 *
 * @author rmatamoros
 */
public class XmlExporter {

    private static final Logger LOG = Logger.getLogger(XmlExporter.class.getName());
    private static final String INDENT = "  ";

    private final XMLStreamWriter w;
    private int depth = 0;

    private XmlExporter(XMLStreamWriter w) {
        this.w = w;
    }

    // ---------------------- API pública -------------------------

    /** Exporta una librería .pll completa a un archivo XML. */
    static void exportLibrary(PlsqlModule lib, String fileName, Path destino) throws IOException {
        write(destino, x -> {
            x.start("Module");
            x.attr("type", "PLL");
            x.attr("name", lib.getName());
            x.attr("file", fileName);
            x.properties(lib);
            x.list(lib.getAttachedLibraries(), "AttachedLibrary");
            x.list(lib.getProgramUnits(), "ProgramUnit");
            x.otrosHijos(lib, "AttachedLibrary", "ProgramUnit");
            x.end();
        });
    }

    /** Exporta una forma .fmb completa a un archivo XML. */
    static void exportForm(FormModule fmd, String fileName, Path destino) throws IOException {
        write(destino, x -> {
            x.start("Module");
            x.attr("type", "FMB");
            x.attr("name", fmd.getName());
            x.attr("file", fileName);
            x.properties(fmd);
            x.list(fmd.getAttachedLibraries(), "AttachedLibrary");
            x.list(fmd.getModuleParameters(), "ModuleParameter");
            x.list(fmd.getTriggers(), "Trigger");
            x.list(fmd.getAlerts(), "Alert");
            x.list(fmd.getCanvases(), "Canvas");
            x.list(fmd.getWindows(), "Window");
            x.list(fmd.getLOVs(), "LOV");
            x.list(fmd.getRecordGroups(), "RecordGroup");
            x.list(fmd.getObjectGroups(), "ObjectGroup");
            x.list(fmd.getPropertyClasses(), "PropertyClass");
            x.list(fmd.getVisualAttributes(), "VisualAttribute");
            x.list(fmd.getMenus(), "Menu");
            x.list(fmd.getProgramUnits(), "ProgramUnit");
            x.otrosHijos(fmd, "AttachedLibrary", "ModuleParameter", "Trigger", "Alert", "Canvas", "Window", "LOV",
                    "RecordGroup", "ObjectGroup", "PropertyClass", "VisualAttribute", "Menu", "ProgramUnit", "Block");

            JdapiIterator blocks = fmd.getBlocks();
            while (blocks != null && blocks.hasNext()) {
                Block block = (Block) blocks.next();
                x.start("Block");
                x.attr("name", block.getName());
                x.properties(block);
                x.list(block.getTriggers(), "Trigger");
                x.otrosHijos(block, "Trigger", "Item");

                JdapiIterator items = block.getItems();
                while (items != null && items.hasNext()) {
                    Item item = (Item) items.next();
                    x.start("Item");
                    x.attr("name", item.getName());
                    x.properties(item);
                    x.list(item.getTriggers(), "Trigger");
                    x.otrosHijos(item, "Trigger");
                    x.end();
                }
                x.end();
            }
            x.end();
        });
    }

    /** Exporta un menú .mmb completo a un archivo XML. */
    static void exportMenu(MenuModule menu, String fileName, Path destino) throws IOException {
        write(destino, x -> {
            x.start("Module");
            x.attr("type", "MMB");
            x.attr("name", menu.getName());
            x.attr("file", fileName);
            x.properties(menu);
            x.otrosHijos(menu);
            x.end();
        });
    }

    /** Exporta una librería de objetos .olb completa a un archivo XML, con los objetos de cada pestaña. */
    static void exportObjectLibrary(ObjectLibrary lib, String fileName, Path destino) throws IOException {
        write(destino, x -> {
            x.start("Module");
            x.attr("type", "OLB");
            x.attr("name", lib.getName());
            x.attr("file", fileName);
            x.properties(lib);
            JdapiIterator tabs = lib.getObjectLibraryTabs();
            while (tabs != null && tabs.hasNext()) {
                ObjectLibraryTab tab = (ObjectLibraryTab) tabs.next();
                x.start("ObjectLibraryTab");
                x.attr("name", tab.getName());
                x.properties(tab);
                JdapiIterator objetos = tab.getTabObjects();
                while (objetos != null && objetos.hasNext()) {
                    JdapiObject obj = (JdapiObject) objetos.next();
                    x.objeto(obj, ChildObjects.clase(obj));
                }
                x.end();
            }
            x.end();
        });
    }

    // ---------------------- Escritura de objetos -------------------------

    /** Escribe cada objeto del iterador como un elemento con sus propiedades y, si aplica, su código. */
    private void list(JdapiIterator it, String tag) throws XMLStreamException {
        while (it != null && it.hasNext()) {
            objeto((JdapiObject) it.next(), tag);
        }
    }

    private void objeto(JdapiObject obj, String tag) throws XMLStreamException {
        start(tag);
        attr("name", obj.getName());
        properties(obj);
        if (obj instanceof ProgramUnit) {
            text(((ProgramUnit) obj).getProgramUnitText());
        } else if (obj instanceof Trigger) {
            text(((Trigger) obj).getTriggerText());
        }
        otrosHijos(obj);
        end();
    }

    /** Escribe los hijos cuya clase no esté entre las indicadas, que son las que ya se escribieron. */
    private void otrosHijos(JdapiObject padre, String... yaEscritas) throws XMLStreamException {
        if (depth > 15) {
            return;   // tope por si dos objetos se contienen entre sí
        }
        List<String> omitir = Arrays.asList(yaEscritas);
        for (Map.Entry<String, List<JdapiObject>> grupo : ChildObjects.hijosPorClase(padre).entrySet()) {
            if (!omitir.contains(grupo.getKey())) {
                for (JdapiObject hijo : grupo.getValue()) {
                    objeto(hijo, grupo.getKey());
                }
            }
        }
    }

    /** Escribe todas las propiedades del objeto (vía metadatos JDAPI), excepto los textos de código. */
    private void properties(JdapiObject obj) throws XMLStreamException {
        JdapiIterator metaProps = obj.getMetaProperties();
        if (metaProps == null || !metaProps.hasNext()) {
            return;
        }
        start("Properties");
        while (metaProps.hasNext()) {
            JdapiMetaProperty meta = (JdapiMetaProperty) metaProps.next();
            String desc = meta.getPropertyDescription();

            // El código se escribe aparte en <Text> (CDATA)
            if ("Program Unit Text".equals(desc) || "Trigger Text".equals(desc)) {
                continue;
            }

            Object value = PropertyReader.safeReadProperty(obj, meta.getPropertyId(), meta.getPropertyType());
            newline();
            w.writeStartElement("Property");
            w.writeAttribute("name", clean(meta.getPropertyName()));
            w.writeAttribute("description", clean(desc));
            if (value != null) {
                w.writeCharacters(clean(value.toString()));
            }
            w.writeEndElement();
        }
        end();
    }

    /** Escribe el código PL/SQL en un bloque CDATA, protegiendo la secuencia "]]>". */
    private void text(String code) throws XMLStreamException {
        newline();
        w.writeStartElement("Text");
        if (code != null && !code.isEmpty()) {
            String[] parts = clean(code).split("]]>", -1);
            for (int i = 0; i < parts.length; i++) {
                String part = parts[i];
                if (i < parts.length - 1) {
                    part = part + "]]";      // se cierra el CDATA justo antes de ">"
                }
                if (i > 0) {
                    part = ">" + part;
                }
                w.writeCData(part);
            }
        }
        w.writeEndElement();
    }

    // ---------------------- Helpers de XML -------------------------

    private void start(String tag) throws XMLStreamException {
        newline();
        w.writeStartElement(tag);
        depth++;
    }

    private void end() throws XMLStreamException {
        depth--;
        newline();
        w.writeEndElement();
    }

    private void attr(String name, String value) throws XMLStreamException {
        w.writeAttribute(name, clean(value));
    }

    private void newline() throws XMLStreamException {
        StringBuilder sb = new StringBuilder("\n");
        for (int i = 0; i < depth; i++) {
            sb.append(INDENT);
        }
        w.writeCharacters(sb.toString());
    }

    /** Elimina caracteres no válidos en XML 1.0 (p. ej. controles binarios dentro del texto de Forms). */
    private static String clean(String s) {
        if (s == null) {
            return "";
        }
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == 0x9 || c == 0xA || c == 0xD
                    || (c >= 0x20 && c <= 0xD7FF)
                    || (c >= 0xE000 && c <= 0xFFFD)
                    || Character.isSurrogate(c)) {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    // ---------------------- Manejo del archivo -------------------------

    @FunctionalInterface
    private interface Body {
        void accept(XmlExporter x) throws XMLStreamException;
    }

    private static void write(Path destino, Body body) throws IOException {
        if (destino.getParent() != null) {
            Files.createDirectories(destino.getParent());
        }
        try (OutputStream out = new BufferedOutputStream(Files.newOutputStream(destino))) {
            XMLStreamWriter w = XMLOutputFactory.newInstance().createXMLStreamWriter(out, "UTF-8");
            try {
                w.writeStartDocument("UTF-8", "1.0");
                body.accept(new XmlExporter(w));
                w.writeCharacters("\n");
                w.writeEndDocument();
                w.flush();
            } finally {
                w.close();
            }
        } catch (XMLStreamException ex) {
            LOG.log(Level.SEVERE, "Error generando XML: " + destino, ex);
            throw new IOException("Error generando XML: " + destino, ex);
        }
        LOG.info(() -> "XML generado: " + destino);
    }
}

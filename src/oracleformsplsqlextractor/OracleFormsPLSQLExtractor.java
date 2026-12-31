/*
 * Click nbfs://nbhost/SystemFileSystem/Templates/Licenses/license-default.txt to change this license
 * Click nbfs://nbhost/SystemFileSystem/Templates/Classes/Main.java to edit this template
 */
package oracleformsplsqlextractor;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;
import oracle.forms.jdapi.Block;
import oracle.forms.jdapi.FormModule;
import oracle.forms.jdapi.Item;
import oracle.forms.jdapi.Jdapi;
import oracle.forms.jdapi.JdapiIterator;
import oracle.forms.jdapi.ProgramUnit;
import oracle.forms.jdapi.*;
import oracle.forms.jdapi.Trigger;

/**
 *
 * @author rmatamoros
 */
public class OracleFormsPLSQLExtractor {

private static final Logger LOG = Logger.getLogger(OracleFormsPLSQLExtractor.class.getName());
    private static boolean huboErrores = false;

    public static void main(String[] args) {
        // Con argumentos: comandos sobre un program unit puntual (list/read/write/create).
        // Sin argumentos: extracción completa de la carpeta actual, como siempre.
        if (args.length > 0) {
            int rc;
            try {
                rc = ProgramUnitTool.run(args);
            } catch (LinkageError ex) {
                System.exit(informarFaltaBiblioteca(ex));
                return;
            }
            try {
                apagarJdapi();
            } catch (LinkageError ex) {
                // deploy no usa JDAPI: si terminó bien, no debe fallar por esto.
                if (!args[0].equalsIgnoreCase("deploy")) {
                    rc = informarFaltaBiblioteca(ex);
                }
            }
            System.exit(rc);
        }

        try {
            extraerCarpetaActual();
        } catch (LinkageError ex) {
            System.exit(informarFaltaBiblioteca(ex));
        }
        if (huboErrores) {
            LOG.severe("La extracción terminó con errores: hay módulos incompletos o sin extraer.");
            System.exit(1);
        }
    }

    private static void apagarJdapi() {
        try {
            Jdapi.shutdown();
        } catch (Exception e) {
            // Algunas versiones de JDAPI fallan si ya está apagado
        }
    }

    /**
     * Explica que falta la biblioteca nativa de Forms y devuelve el código de salida. La primera llamada
     * a JDAPI falla con UnsatisfiedLinkError y las siguientes con NoClassDefFoundError; cualquier otro
     * error de carga (por ejemplo, un jar que falta) se deja pasar.
     */
    private static int informarFaltaBiblioteca(LinkageError ex) {
        boolean nativa = String.valueOf(ex.getMessage()).startsWith("Could not initialize class oracle.forms.");
        for (Throwable t = ex; t != null; t = t.getCause()) {
            nativa |= t instanceof UnsatisfiedLinkError;
        }
        if (!nativa) {
            throw ex;
        }
        // instalar.py busca "UnsatisfiedLinkError" en la salida: el texto de la excepción debe mostrarse.
        System.err.println(String.join(System.lineSeparator(),
                "ERROR: Java no pudo cargar la biblioteca nativa de Forms (frmjapi).",
                "  - Agregue la carpeta bin del Oracle Home de Forms al PATH y abra una consola nueva.",
                "  - Use un Java de los mismos bits que Forms. El actual es de "
                        + System.getProperty("sun.arch.data.model", "?") + " bits: " + System.getProperty("java.home"),
                "Detalle: " + ex));
        return 1;
    }

    private static void extraerCarpetaActual() {
        try {
            File curDir = new File(".");
            Path current = curDir.toPath().toAbsolutePath().normalize();

            File[] fmbFiles = curDir.listFiles((dir, name) -> name.toLowerCase().endsWith(".fmb"));
            File[] pllFiles = curDir.listFiles((dir, name) -> name.toLowerCase().endsWith(".pll"));

            File[] mmbFiles = curDir.listFiles((dir, name) -> name.toLowerCase().endsWith(".mmb"));
            File[] olbFiles = curDir.listFiles((dir, name) -> name.toLowerCase().endsWith(".olb"));

            boolean hayArchivos = (fmbFiles != null && fmbFiles.length > 0)
                                || (pllFiles != null && pllFiles.length > 0)
                                || (mmbFiles != null && mmbFiles.length > 0)
                                || (olbFiles != null && olbFiles.length > 0);
            if (!hayArchivos) {
                LOG.info("No se encontraron archivos .fmb, .pll, .mmb ni .olb en: " + current);
                return;
            }

            if (fmbFiles != null) {
                for (File fmb : fmbFiles) {
                    procesarForma(fmb);
                }
            }

            if (pllFiles != null) {
                for (File pll : pllFiles) {
                    procesarLibreria(pll);
                }
            }

            if (mmbFiles != null) {
                for (File mmb : mmbFiles) {
                    procesarSoloLectura(mmb);
                }
            }

            if (olbFiles != null) {
                for (File olb : olbFiles) {
                    procesarSoloLectura(olb);
                }
            }

        } catch (Exception ex) {
            registrarError("Error en main", ex);
        } finally {
            // Apagar JDAPI una sola vez, al terminar todos los módulos.
            // Si se apaga después de cada módulo, el siguiente open() puede fallar o tumbar la JVM.
            try {
                apagarJdapi();
            } catch (NoClassDefFoundError e) {
                // JDAPI no llegó a cargarse: no debe ocultar el error original, que explica la causa.
            }
        }
    }

    /** Registra un error que no detiene la extracción, pero que debe reflejarse en el código de salida. */
    private static void registrarError(String mensaje, Exception ex) {
        huboErrores = true;
        LOG.log(Level.SEVERE, mensaje, ex);
    }
    
    private static void procesarForma(File fmbFile) {
        FormModule forma = null;

        try {
            LOG.info(() -> "Abriendo forma física: " + fmbFile.getName());

            // Abrir forma Oracle Forms
            forma = FormModule.open(fmbFile.getPath());

            // Log útil: nombre físico vs lógico
            /*LOG.info(() -> String.format(
                    "Nombre físico: %s | Nombre lógico: %s",
                    fmbFile.getName(),
                    forma.getName()
            ));*/

            // Obtener nombre físico sin extensión (.fmb)
            String nombreFisico = fmbFile.getName();
            int dotIndex = nombreFisico.lastIndexOf('.');
            if (dotIndex > 0) {
                nombreFisico = nombreFisico.substring(0, dotIndex);
            }

            // Calcular carpeta destino basada en el nombre físico
            Path formaFolder;
            if (fmbFile.getParentFile() != null) {
                formaFolder = fmbFile.getParentFile().toPath().resolve(nombreFisico);
            } else {
                formaFolder = Paths.get(nombreFisico);
            }

            // Preparar carpeta
            LOG.info(() -> "Preparando carpeta destino: " + formaFolder);
            FileHelper.clearFolderIfExists(formaFolder);
            Files.createDirectories(formaFolder);

            //LOG.info(() -> "Procesando forma: " + nombreFisico);

            // Extracciones de código PLSQL
            extractTriggersOfForm(forma, formaFolder);
            extractBlockTriggers(forma, formaFolder);
            extractItemTriggers(forma, formaFolder);
            ProgramUnitExports programUnits = programUnits(forma.getProgramUnits(), fmbFile.getName());
            extractProgramUnits(programUnits, formaFolder);

            // Exportar propiedades
            exportAllProperties(forma, formaFolder, programUnits);
            exportarOtrosObjetos(forma, formaFolder);

            // Exportar forma completa a XML
            try {
                XmlExporter.exportForm(forma, fmbFile.getName(), formaFolder.resolve(nombreFisico + ".xml"));
            } catch (IOException ex) {
                registrarError("Error generando XML de forma: " + fmbFile.getName(), ex);
            }

        } catch (IOException ex) {
            registrarError("Error de I/O procesando forma: " + fmbFile.getName(), ex);
        } catch (Exception ex) {
            registrarError("Error inesperado procesando forma: " + fmbFile.getName(), ex);
        } finally {

            // Liberar recursos de Forms
            if (forma != null) {
                try {
                    forma.destroy();
                } catch (Exception e) {
                    LOG.log(Level.WARNING, "Error destruyendo forma", e);
                }
            }

            // Jdapi.shutdown() se ejecuta una sola vez al final del main
        }
    }
    

    private static void procesarLibreria(File pllFile) {
        PlsqlModule libreria = null;
        try {
            LOG.info(() -> "Abriendo librería: " + pllFile.getName());

            libreria = PlsqlModule.open(pllFile.getPath());

            String nombreFisico = pllFile.getName();
            int dotIndex = nombreFisico.lastIndexOf('.');
            if (dotIndex > 0) {
                nombreFisico = nombreFisico.substring(0, dotIndex);
            }

            Path libFolder;
            if (pllFile.getParentFile() != null) {
                libFolder = pllFile.getParentFile().toPath().resolve(nombreFisico);
            } else {
                libFolder = Paths.get(nombreFisico);
            }

            LOG.info(() -> "Preparando carpeta destino: " + libFolder);
            FileHelper.clearFolderIfExists(libFolder);
            Files.createDirectories(libFolder);

            ProgramUnitExports programUnits = programUnits(libreria.getProgramUnits(), pllFile.getName());
            extractLibraryProgramUnits(programUnits, libFolder);
            exportLibraryProperties(libreria, libFolder, programUnits);
            exportarOtrosObjetos(libreria, libFolder);

            // Exportar librería completa a XML
            try {
                XmlExporter.exportLibrary(libreria, pllFile.getName(), libFolder.resolve(nombreFisico + ".xml"));
            } catch (IOException ex) {
                registrarError("Error generando XML de librería: " + pllFile.getName(), ex);
            }

        } catch (IOException ex) {
            registrarError("Error de I/O procesando librería: " + pllFile.getName(), ex);
        } catch (Exception ex) {
            registrarError("Error inesperado procesando librería: " + pllFile.getName(), ex);
        } finally {
            if (libreria != null) {
                try {
                    libreria.destroy();
                } catch (Exception e) {
                    LOG.log(Level.WARNING, "Error destruyendo librería", e);
                }
            }
            // Jdapi.shutdown() se ejecuta una sola vez al final del main
        }
    }

    /**
     * Extrae un menú .mmb o una librería de objetos .olb. La carpeta lleva el tipo (menu.mmb → menu_mmb)
     * porque suele haber una forma o librería con el mismo nombre, y la carpeta se borra antes de extraer.
     */
    private static void procesarSoloLectura(File archivo) {
        JdapiModule modulo = null;
        String nombre = archivo.getName();
        try {
            LOG.info(() -> "Abriendo módulo: " + nombre);
            boolean esMenu = nombre.toLowerCase(Locale.ROOT).endsWith(".mmb");
            modulo = esMenu ? MenuModule.open(archivo.getPath()) : ObjectLibrary.open(archivo.getPath());

            String nombreFisico = nombre.substring(0, nombre.lastIndexOf('.'));
            Path carpeta = archivo.toPath().resolveSibling(nombreFisico + (esMenu ? "_mmb" : "_olb"));
            LOG.info(() -> "Preparando carpeta destino: " + carpeta);
            FileHelper.clearFolderIfExists(carpeta);
            Files.createDirectories(carpeta);

            List<ModuleCode.Pieza> piezas = esMenu
                    ? ModuleCode.deMenu((MenuModule) modulo) : ModuleCode.deLibreria((ObjectLibrary) modulo);
            List<String> nombres = ModuleCode.nombresDeArchivo(piezas);
            for (int i = 0; i < piezas.size(); i++) {
                writePlsql(carpeta.resolve(nombres.get(i) + ".sql"), piezas.get(i).texto);
            }

            Path xml = carpeta.resolve(nombreFisico + ".xml");
            exportJdapiObjectProperties(modulo, carpeta.resolve(modulo.getName() + (esMenu ? ".mmbprops" : ".olbprops")));
            if (esMenu) {
                ChildObjects.exportarPropiedades(modulo, carpeta);
                XmlExporter.exportMenu((MenuModule) modulo, nombre, xml);
            } else {
                ChildObjects.exportarLibreria((ObjectLibrary) modulo, carpeta);
                XmlExporter.exportObjectLibrary((ObjectLibrary) modulo, nombre, xml);
            }
        } catch (Exception ex) {
            registrarError("Error procesando " + nombre, ex);
        } finally {
            if (modulo != null) {
                try {
                    modulo.destroy();
                } catch (Exception e) {
                    LOG.log(Level.WARNING, "Error liberando " + nombre, e);
                }
            }
        }
    }

    /*private static void procesarForma(File fmbFile, Path pdcPath) {
        FormModule forma = null;
        try {
            LOG.info("Abriendo forma: " + fmbFile.getName());
            forma = FormModule.open(fmbFile.getPath());
            //Path formaFolder = fmbFile.getName().toString();

            Path formaFolder = fmbFile.getParentFile().toPath().resolve(forma.getName());

            // Limpiar carpeta si existe y crear
            FileHelper.clearFolderIfExists(formaFolder);
            Files.createDirectories(formaFolder);

            LOG.info("Procesando Forma: " + forma.getName());

            // Extracciones de código PLSQL
            extractTriggersOfForm(forma, formaFolder, pdcPath);
            extractBlockTriggers(forma, formaFolder, pdcPath);
            extractItemTriggers(forma, formaFolder, pdcPath);
            extractProgramUnits(forma, formaFolder, pdcPath);

            // Propiedades (usando método genérico)
            exportAllProperties(forma, formaFolder);

        } catch (Exception ex) {
            LOG.log(Level.SEVERE, "Error procesando forma: " + fmbFile.getName(), ex);
        } finally {
            try {
                if (forma != null) {
                    forma.destroy();
                }
            } catch (Exception e) {
                LOG.log(Level.WARNING, "Error destrucción forma", e);
            }
            try {
                Jdapi.shutdown();
            } catch (Exception e) {
                // Algunas versiones de JDAPI requieren shutdown; ignorar fallos
            }
        }
    }*/

    // ---------------------- Extracción de PLSQL -------------------------

    private static void extractTriggersOfForm(FormModule fmd, Path targetFolder) {
        JdapiIterator triggers = fmd.getTriggers();
        while (triggers.hasNext()) {
            Trigger t = (Trigger) triggers.next();
            String fileName = "TRIGGER_" + t.getName() + ".sql";
            Path destination = targetFolder.resolve(fileName);
            writePlsql(destination, t.getTriggerText());
        }
    }

    private static void extractBlockTriggers(FormModule fmd, Path targetFolder) {
        JdapiIterator blocks = fmd.getBlocks();
        while (blocks.hasNext()) {
            Block block = (Block) blocks.next();
            JdapiIterator trigs = block.getTriggers();
            while (trigs.hasNext()) {
                Trigger bt = (Trigger) trigs.next();
                String fileName = block.getName() + "_TRIGGER_" + bt.getName() + ".sql";
                Path destination = targetFolder.resolve(fileName);
                writePlsql(destination, bt.getTriggerText());
            }
        }
    }

    private static void extractItemTriggers(FormModule fmd, Path targetFolder) {
        JdapiIterator blocks = fmd.getBlocks();
        while (blocks.hasNext()) {
            Block block = (Block) blocks.next();
            JdapiIterator items = block.getItems();
            while (items.hasNext()) {
                Item item = (Item) items.next();
                JdapiIterator trigs = item.getTriggers();
                while (trigs.hasNext()) {
                    Trigger it = (Trigger) trigs.next();
                    String fileName = block.getName() + "-" + item.getName() + "_TRIGGER_" + it.getName() + ".sql";
                    Path destination = targetFolder.resolve(fileName);
                    writePlsql(destination, it.getTriggerText());
                }
            }
        }
    }

    /** Spec y body de un paquete se llaman igual: el tipo en el nombre evita que uno sobrescriba al otro. */
    static String nombreArchivo(JdapiObject obj) {
        if (obj instanceof ProgramUnit) {
            int tipo = ((ProgramUnit) obj).getProgramUnitType();
            if (tipo == JdapiTypes.PGTY_PACKAGESPEC_CTID) return obj.getName() + ".SPEC";
            if (tipo == JdapiTypes.PGTY_PACKAGEBODY_CTID) return obj.getName() + ".BODY";
        }
        return obj.getName();
    }

    private static final class ProgramUnitExports {
        final List<ProgramUnit> units;
        final List<String> fileNames;

        ProgramUnitExports(List<ProgramUnit> units, List<String> fileNames) {
            this.units = units;
            this.fileNames = fileNames;
        }
    }

    private static ProgramUnitExports programUnits(JdapiIterator iterator, String modulo) {
        List<ProgramUnit> units = new ArrayList<>();
        while (iterator != null && iterator.hasNext()) {
            units.add((ProgramUnit) iterator.next());
        }
        if (units.isEmpty()) {
            LOG.fine("No hay Program Units en " + modulo);
        }

        Map<String, Integer> counts = new HashMap<>();
        for (ProgramUnit pu : units) {
            String base = nombreArchivo(pu).toLowerCase(Locale.ROOT);
            counts.put(base, counts.getOrDefault(base, 0) + 1);
        }

        Set<String> assigned = new HashSet<>();
        List<String> fileNames = new ArrayList<>();
        boolean duplicates = false;
        for (ProgramUnit pu : units) {
            String base = nombreArchivo(pu);
            if (counts.get(base.toLowerCase(Locale.ROOT)) > 1) {
                base += "." + nombreTipoProgramUnit(pu);
                duplicates = true;
            }
            String candidate = base;
            int suffix = 2;
            while (!assigned.add(candidate.toLowerCase(Locale.ROOT))) {
                candidate = base + "_" + suffix++;
            }
            fileNames.add(candidate);
        }
        if (duplicates) {
            LOG.warning("Hay program units con nombres repetidos en " + modulo
                    + "; se exportarán en archivos separados con el tipo en el nombre.");
        }
        return new ProgramUnitExports(units, fileNames);
    }

    private static String nombreTipoProgramUnit(ProgramUnit pu) {
        int tipo = pu.getProgramUnitType();
        if (tipo == JdapiTypes.PGTY_PROCEDURE_CTID) return "PROCEDURE";
        if (tipo == JdapiTypes.PGTY_FUNCTION_CTID) return "FUNCTION";
        if (tipo == JdapiTypes.PGTY_PACKAGESPEC_CTID) return "SPEC";
        if (tipo == JdapiTypes.PGTY_PACKAGEBODY_CTID) return "BODY";
        return "TIPO_" + tipo;
    }

    private static void extractProgramUnits(ProgramUnitExports exports, Path targetFolder) {
        for (int i = 0; i < exports.units.size(); i++) {
            ProgramUnit pu = exports.units.get(i);
            Path destination = targetFolder.resolve(exports.fileNames.get(i) + ".sql");
            writePlsql(destination, pu.getProgramUnitText());
        }
    }

    /**
     * Escribe el PL/SQL en formato canónico (SQLFormatter.canonical) para que dos extracciones
     * del mismo código queden idénticas y WinMerge muestre solo cambios reales.
     */
    private static void writePlsql(Path destination, String plsqlText) {
        try {
            FileHelper.writeStringToFile(destination, SQLFormatter.canonical(plsqlText));
        } catch (IOException ex) {
            registrarError("Error escribiendo PLSQL en: " + destination, ex);
        }
    }

    // ---------------------- Extracción de propiedades (genérico) -------------------------

    private static void exportAllProperties(FormModule fmd, Path targetFolder, ProgramUnitExports programUnits) {
        // Entidades varias: Alerts, AttachedLibraries, Canvases, LOVs, ObjectGroups,
        // ModuleParameters, ProgramUnits, Menus, PropertyClasses, RecordGroups,
        // VisualAttributes, Windows, Blocks, Items, Triggers (form/block/item)

        // Form-level triggers: ya se exportaron los textos, pero exportamos sus propiedades
        exportIteratorProperties(fmd.getTriggers(), targetFolder, fmd.getName(), "tr");

        exportIteratorProperties(fmd.getAlerts(), targetFolder, fmd.getName(), "al");
        exportIteratorProperties(fmd.getAttachedLibraries(), targetFolder, fmd.getName(), "lib");
        exportIteratorProperties(fmd.getCanvases(), targetFolder, fmd.getName(), "can");
        exportIteratorProperties(fmd.getLOVs(), targetFolder, fmd.getName(), "lov");
        exportIteratorProperties(fmd.getObjectGroups(), targetFolder, fmd.getName(), "obj");
        exportIteratorProperties(fmd.getModuleParameters(), targetFolder, fmd.getName(), "par");
        exportProgramUnitProperties(programUnits, targetFolder);
        exportIteratorProperties(fmd.getMenus(), targetFolder, fmd.getName(), "menu");
        exportIteratorProperties(fmd.getPropertyClasses(), targetFolder, fmd.getName(), "pcl");
        exportIteratorProperties(fmd.getRecordGroups(), targetFolder, fmd.getName(), "grp");
        exportIteratorProperties(fmd.getVisualAttributes(), targetFolder, fmd.getName(), "va");
        exportIteratorProperties(fmd.getWindows(), targetFolder, fmd.getName(), "win");

        // Blocks and their items and triggers
        JdapiIterator blocks = fmd.getBlocks();
        while (blocks.hasNext()) {
            Block block = (Block) blocks.next();
            // propiedades del bloque
            exportJdapiObjectProperties(block, targetFolder.resolve(block.getName() + ".bl"));

            // propiedades de triggers de bloque
            JdapiIterator blockTriggers = block.getTriggers();
            while (blockTriggers.hasNext()) {
                Trigger bt = (Trigger) blockTriggers.next();
                exportJdapiObjectProperties(bt, targetFolder.resolve(block.getName() + "_" + bt.getName() + ".bltr"));
            }

            // items
            JdapiIterator items = block.getItems();
            while (items.hasNext()) {
                Item item = (Item) items.next();
                exportJdapiObjectProperties(item, targetFolder.resolve(block.getName() + "_" + item.getName() + ".it"));

                // item triggers
                JdapiIterator itemTriggers = item.getTriggers();
                while (itemTriggers.hasNext()) {
                    Trigger it = (Trigger) itemTriggers.next();
                    exportJdapiObjectProperties(it, targetFolder.resolve(block.getName() + "-" + item.getName() + "_" + it.getName() + ".ittr"));
                }
            }
        }

        // Finalmente, form-level properties (no duplicar triggers)
        exportJdapiObjectProperties(fmd, targetFolder.resolve(fmd.getName() + ".frmprops"));
    }

    /** Un fallo aquí se registra, pero no impide exportar el XML del módulo. */
    private static void exportarOtrosObjetos(JdapiModule modulo, Path targetFolder) {
        try {
            ChildObjects.exportar(modulo, targetFolder);
        } catch (Exception ex) {
            registrarError("Error exportando los demás objetos de " + modulo.getName(), ex);
        }
    }

    private static void exportIteratorProperties(JdapiIterator iterator, Path targetFolder, String formName, String extension) {
        if (iterator == null) return;
        if (!iterator.hasNext()) return;
        while (iterator.hasNext()) {
            JdapiObject obj = (JdapiObject) iterator.next();
            Path destino = targetFolder.resolve(nombreArchivo(obj) + "." + extension);
            exportJdapiObjectProperties(obj, destino);
        }
    }

    private static void exportJdapiObjectProperties(JdapiObject obj, Path destino) {
        try {
            String contenido = PropertyReader.readPropertiesToString(obj);
            FileHelper.writeStringToFile(destino, contenido);
        } catch (Exception ex) {
            registrarError("Error exportando propiedades de " + (obj == null ? "<null>" : obj.getName()), ex);
        }
    }

    // ---------------------- Extracción de librerías PLL -------------------------

    private static void extractLibraryProgramUnits(ProgramUnitExports exports, Path targetFolder) {
        for (int i = 0; i < exports.units.size(); i++) {
            ProgramUnit pu = exports.units.get(i);
            Path destination = targetFolder.resolve(exports.fileNames.get(i) + ".sql");
            writePlsql(destination, pu.getProgramUnitText());
        }
    }

    private static void exportLibraryProperties(PlsqlModule lib, Path targetFolder, ProgramUnitExports programUnits) {
        exportProgramUnitProperties(programUnits, targetFolder);
        exportJdapiObjectProperties(lib, targetFolder.resolve(lib.getName() + ".pllprops"));
    }

    private static void exportProgramUnitProperties(ProgramUnitExports exports, Path targetFolder) {
        for (int i = 0; i < exports.units.size(); i++) {
            exportJdapiObjectProperties(exports.units.get(i), targetFolder.resolve(exports.fileNames.get(i) + ".pu"));
        }
    }
}

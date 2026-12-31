package oracleformsplsqlextractor;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import oracle.forms.jdapi.JdapiIterator;
import oracle.forms.jdapi.JdapiObject;
import oracle.forms.jdapi.Menu;
import oracle.forms.jdapi.MenuItem;
import oracle.forms.jdapi.MenuModule;
import oracle.forms.jdapi.ObjectLibrary;
import oracle.forms.jdapi.ProgramUnit;
import oracle.forms.jdapi.Trigger;

/**
 * Reúne el código PL/SQL de los menús (.mmb) y de las librerías de objetos (.olb), solo para lectura.
 *
 * Cada código se identifica con la ruta de nombres que lleva a él, separada por puntos:
 * MENÚ.ITEM en un menú y, en una librería de objetos, OBJETO o GRUPO.OBJETO.HIJO...
 */
final class ModuleCode {

    static final String ITEM_DE_MENU = "MENUITEM";
    static final String TRIGGER = "TRIGGER";
    static final String INICIO = "STARTUP";

    private static final int MAX_NIVELES = 12;

    /** Un código con su ruta y su tipo. */
    static final class Pieza {
        final String ruta;
        final String tipo;
        final String texto;

        Pieza(String ruta, String tipo, String texto) {
            this.ruta = ruta;
            this.tipo = tipo;
            this.texto = texto == null ? "" : texto;
        }
    }

    private ModuleCode() {
    }

    static List<Pieza> deMenu(MenuModule menu) {
        List<Pieza> piezas = new ArrayList<>();
        String inicio = menu.getStartupCode();
        if (inicio != null && !inicio.trim().isEmpty()) {
            piezas.add(new Pieza("STARTUP_CODE", INICIO, inicio));
        }
        for (JdapiIterator it = menu.getProgramUnits(); it != null && it.hasNext();) {
            agregar((JdapiObject) it.next(), "", piezas, 0);
        }
        for (JdapiIterator it = menu.getMenus(); it != null && it.hasNext();) {
            Menu m = (Menu) it.next();
            for (JdapiIterator items = m.getMenuItems(); items != null && items.hasNext();) {
                agregar((JdapiObject) items.next(), m.getName() + ".", piezas, 0);
            }
        }
        return piezas;
    }

    static List<Pieza> deLibreria(ObjectLibrary libreria) {
        List<Pieza> piezas = new ArrayList<>();
        for (JdapiIterator it = libreria.getObjectLibraryObjects(); it != null && it.hasNext();) {
            agregar((JdapiObject) it.next(), "", piezas, 0);
        }
        return piezas;
    }

    private static void agregar(JdapiObject obj, String prefijo, List<Pieza> piezas, int nivel) {
        String ruta = prefijo + obj.getName();
        if (obj instanceof ProgramUnit) {
            piezas.add(new Pieza(ruta, ProgramUnitTool.nombreTipo(((ProgramUnit) obj).getProgramUnitType()),
                    ((ProgramUnit) obj).getProgramUnitText()));
        } else if (obj instanceof Trigger) {
            piezas.add(new Pieza(ruta, TRIGGER, ((Trigger) obj).getTriggerText()));
        } else if (obj instanceof MenuItem) {
            String codigo = ((MenuItem) obj).getMenuItemCode();
            if (codigo != null && !codigo.trim().isEmpty()) {   // los separadores y submenús no tienen
                piezas.add(new Pieza(ruta, ITEM_DE_MENU, codigo));
            }
        }
        if (nivel >= MAX_NIVELES) {
            throw new IllegalStateException("Demasiados niveles de objetos en " + ruta);
        }
        for (Map.Entry<String, List<JdapiObject>> grupo : ChildObjects.hijosPorClase(obj).entrySet()) {
            for (JdapiObject hijo : grupo.getValue()) {
                agregar(hijo, ruta + ".", piezas, nivel + 1);
            }
        }
    }

    /** Nombres de archivo sin extensión, en el orden de las piezas y sin repetir. */
    static List<String> nombresDeArchivo(List<Pieza> piezas) {
        List<String> nombres = new ArrayList<>();
        Set<String> usados = new HashSet<>();
        for (Pieza p : piezas) {
            String base = ChildObjects.archivo(p.ruta + "." + p.tipo);
            String candidato = base;
            for (int n = 2; !usados.add(candidato.toLowerCase(Locale.ROOT)); n++) {
                candidato = base + "_" + n;
            }
            nombres.add(candidato);
        }
        return nombres;
    }
}

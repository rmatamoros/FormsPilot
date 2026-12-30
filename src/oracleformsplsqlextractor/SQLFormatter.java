package oracleformsplsqlextractor;

import oracle.dbtools.app.Format;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Utilidad para aplicar formato a código SQL usando Oracle SQL Developer Formatter.
 */
public final class SQLFormatter {

    private static final Logger LOG = Logger.getLogger(SQLFormatter.class.getName());

    private SQLFormatter() {
        // Evita instanciación
    }

    /**
     * Obtiene el stacktrace completo de una excepción como String.
     */
    private static String getStackTrace(Exception e) {
        StringWriter writer = new StringWriter();
        try (PrintWriter pw = new PrintWriter(writer)) {
            e.printStackTrace(pw);
        }
        return writer.toString();
    }

    /**
     * Crea y configura una instancia Format con los parámetros deseados.
     */
    public static Format getFormat() {
        Format format = new Format();

        // Opciones generales
        format.options.put("singleLineComments", Format.InlineComments.CommentsUnchanged);
        format.options.put("kwCase", Format.Case.UPPER);
        format.options.put("idCase", Format.Case.NoCaseChange);
        format.options.put("adjustCaseOnly", false);
        format.options.put("formatThreshold", 1);

        // Alineamiento
        format.options.put("alignTabColAliases", false);
        format.options.put("alignTypeDecl", true);
        format.options.put("alignNamedArgs", true);
        format.options.put("alignEquality", true);
        format.options.put("alignAssignments", false);
        format.options.put("alignRight", true);

        // Identación
        format.options.put("identSpaces", 3);
        format.options.put("useTab", false);

        // Saltos de línea
        format.options.put("breaksComma", Format.Breaks.After);
        format.options.put("breaksProcArgs", false);
        format.options.put("breaksConcat", Format.Breaks.Before);
        format.options.put("breaksAroundLogicalConjunctions", Format.Breaks.Before);
        format.options.put("breaksAfterSelect", true);
        format.options.put("commasPerLine", 1);
        format.options.put("breakOnSubqueries", true);
        format.options.put("breakAnsiiJoin", true);
        format.options.put("breakParenCondition", true);
        format.options.put("maxCharLineSize", 120);
        format.options.put("forceLinebreaksBeforeComment", false);
        format.options.put("extraLinesAfterSignificantStatements", Format.BreaksX2.Keep);
        format.options.put("flowControl", Format.FlowControl.IndentedActions);

        // Espacios
        format.options.put("spaceAroundOperators", false);
        format.options.put("spaceAfterCommas", true);
        format.options.put("spaceAroundBrackets", Format.Space.NoSpace);

        return format;
    }

    /**
     * Devuelve el SQL formateado. Si el formateador falla, devuelve el texto original
     * (nunca se pierde código por un error de formato).
     */
    public static String format(String sql) {
        if (sql == null) {
            return "";
        }

        try {
            Format f = getFormat();
            return f.format(sql);
        } catch (Exception e) {
            LOG.log(Level.WARNING, "No se pudo formatear; se conserva el texto original:\n" + getStackTrace(e));
            return sql;
        }
    }

    /**
     * Formato canónico para comparar versiones (p. ej. con WinMerge): aplica el formateador,
     * usa fin de línea \n, quita espacios al final de cada línea y elimina las líneas en blanco.
     * El formateador solo no es estable entre pasadas (mueve líneas en blanco); con esta
     * normalización, canonical(canonical(x)) == canonical(x).
     */
    public static String canonical(String sql) {
        String formateado = format(sql).replace("\r\n", "\n").replace('\r', '\n');
        StringBuilder sb = new StringBuilder(formateado.length());
        for (String linea : formateado.split("\n")) {
            String limpia = linea.replaceAll("[ \t]+$", "");
            if (!limpia.isEmpty()) {
                sb.append(limpia).append('\n');
            }
        }
        return sb.toString();
    }
}

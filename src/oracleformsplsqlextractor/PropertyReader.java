/*
 * To change this license header, choose License Headers in Project Properties.
 * To change this template file, choose Tools | Templates
 * and open the template in the editor.
 */
package oracleformsplsqlextractor;

import oracle.forms.jdapi.*;

/**
 *
 * @author rmatamoros
 */
public class PropertyReader {

        static String readPropertiesToString(JdapiObject jdapiObject) {
            if (jdapiObject == null) return "";
            StringBuilder sb = new StringBuilder();
            JdapiIterator metaProps = jdapiObject.getMetaProperties();

            while (metaProps.hasNext()) {
                JdapiMetaProperty meta = (JdapiMetaProperty) metaProps.next();
                int propertyId = meta.getPropertyId();
                String propertyName = meta.getPropertyName();
                String propertyDesc = meta.getPropertyDescription();
                Class<?> propertyType = meta.getPropertyType();

                // Omitir textos largos que ya se exportaron a archivos .sql
                if ("Program Unit Text".equals(propertyDesc) || "Trigger Text".equals(propertyDesc)
                        || "MenuItemCode".equals(propertyName)) {
                    continue;
                }

                Object value = safeReadProperty(jdapiObject, propertyId, propertyType);
                sb.append(FileHelper.safeText(propertyDesc, propertyName))
                  .append(" = ")
                  .append(value == null ? "<NULO>" : value.toString())
                  .append(System.lineSeparator());
            }
            return sb.toString();
        }

        static Object safeReadProperty(JdapiObject obj, int propertyId, Class<?> propertyType) {
            try {
                if (propertyType == String.class) {
                    return FileHelper.safeText(obj.getStringProperty(propertyId), "<NULO>");
                }
                if (propertyType == Boolean.class) {
                    return Boolean.toString(obj.getBooleanProperty(propertyId));
                }
                if (propertyType == Integer.class) {
                    return Integer.toString(obj.getIntegerProperty(propertyId));
                }
                if (JdapiObject.class.isAssignableFrom(propertyType)) {
                    JdapiObject linked = obj.getObjectProperty(propertyId);
                    return linked == null ? "<NULO>" : linked.getName();
                }
                // Otros tipos: devolver la clase
                return "(tipo no soportado)-" + propertyType;
            } catch (Exception e) {
                return "(error al leer valor)-" + propertyType;
            }
        }
    }
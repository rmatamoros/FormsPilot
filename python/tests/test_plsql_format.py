import unittest

from formstool.plsql_format import format_src, norm_tokens, tokenize

# El mismo procedimiento con dos formatos distintos (como DEV y PROD)
DEV = """PROCEDURE obtiene_secuencia
   (
      pSecuencia IN VARCHAR2,
      pChar1     IN OUT NUMBER -- primer caracter
   ) IS
   vPos number := 1;
BEGIN
   IF pSecuencia IS NULL THEN
      pChar1 := -1;
   ELSE
      SELECT count(*) INTO pChar1 FROM dual WHERE 1 = 1 AND 2 = 2;
   END IF;
EXCEPTION
   WHEN others THEN
      NULL;
END;
"""

PROD = """PROCEDURE obtiene_secuencia(pSecuencia IN VARCHAR2,
                            pChar1 IN OUT NUMBER -- primer caracter
                            )IS
  vPos NUMBER:=1;
begin
  if pSecuencia is null then pChar1 := -1;
  else
    select count(*)
      into pChar1
      from dual
     where 1 = 1
       and 2 = 2;
  end if;
exception when others then null;
end;
"""


class FormatTest(unittest.TestCase):
    def test_dos_formatos_quedan_iguales(self):
        self.assertEqual(format_src(DEV), format_src(PROD))

    def test_no_cambia_tokens(self):
        self.assertEqual(norm_tokens(tokenize(format_src(DEV))), norm_tokens(tokenize(DEV)))

    def test_variables_bind_en_minusculas(self):
        res = format_src("BEGIN :uno.redondeo := :dos; END;")
        self.assertIn(":UNO.redondeo", res)

    def test_idempotente(self):
        una = format_src(DEV)
        self.assertEqual(format_src(una), una)

    def test_conserva_nombres_y_alinea_parametros(self):
        res = format_src(DEV)
        self.assertIn("pSecuencia IN     VARCHAR2,", res)
        self.assertIn("pChar1     IN OUT NUMBER -- primer caracter", res)

    def test_mapa_de_mayusculas(self):
        res = format_src("BEGIN x := CLIENTES.a; END;", {"CLIENTES": "clientes"})
        self.assertIn("clientes.a", res)

    def test_textos_y_comentarios_intactos(self):
        src = "BEGIN msg('Teléfono  :  ' || 'x'); /* a\n   b */ END;"
        res = format_src(src)
        self.assertIn("'Teléfono  :  '", res)


if __name__ == "__main__":
    unittest.main()

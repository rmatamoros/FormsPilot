"""Formateador canonico de PL/SQL.

Reescribe el layout (saltos de linea, sangria, espacios, mayusculas de
palabras clave, alineacion de columnas) de forma determinista a partir de los
tokens, para que dos versiones del mismo codigo con distinto formateo queden
iguales y WinMerge muestre solo los cambios reales.

No cambia tokens: format_src verifica que la secuencia de tokens del resultado
sea identica a la del original y, si no, lanza ValueError.
"""
import os
import re
import shutil

KEYWORDS = set("""
ALL ALTER AND ANY AS ASC BEGIN BETWEEN BODY BOOLEAN BULK BY CASE CHAR CLOSE COLLECT
COMMIT CONSTANT CREATE CURSOR DATE DECLARE DEFAULT DELETE DESC DISTINCT ELSE ELSIF END
EXCEPTION EXCEPTION_INIT EXECUTE EXISTS EXIT FALSE FETCH FOR FORALL FROM FUNCTION GOTO
GROUP HAVING IF IMMEDIATE IN INDEX INSERT INTERSECT INTO IS LIKE LOOP MERGE MINUS NOT
NOTFOUND FOUND ISOPEN ROWCOUNT NULL NUMBER OF ON OPEN OR ORDER OTHERS OUT PACKAGE
PLS_INTEGER BINARY_INTEGER PRAGMA PROCEDURE RAISE RECORD REF RETURN RETURNING REVERSE
ROLLBACK ROWTYPE SAVEPOINT SELECT SET SUBTYPE TABLE THEN TRUE TYPE UNION UPDATE USING
VALUES VARCHAR2 VARCHAR WHEN WHERE WHILE WITH NOCOPY INTEGER LONG ROWID CONTINUE
""".split())

# Palabras clave tras las cuales "(" lleva espacio
SPACE_BEFORE_PAREN = set("""
AND OR NOT IN IS THEN ELSE WHEN SELECT FROM WHERE VALUES RETURN EXISTS INTO
ON SET BY AS OF USING IF ELSIF WHILE CASE HAVING UNION MINUS INTERSECT ALL ANY LIKE BETWEEN
""".split())

DECL_SKIP = {"CURSOR", "TYPE", "SUBTYPE", "PROCEDURE", "FUNCTION", "PRAGMA",
             "BEGIN", "END", "PACKAGE"}

SQL_CLAUSES = {"FROM", "WHERE", "INTO", "ORDER", "GROUP", "HAVING", "UNION",
               "MINUS", "INTERSECT", "VALUES", "SET", "RETURNING", "USING", "CONNECT", "START"}

TOKEN_RE = re.compile(r"""
    (?P<ws>\s+)
  | (?P<lcom>--[^\n]*)
  | (?P<bcom>/\*.*?\*/)
  | (?P<qstr>[nN]?[qQ]'(?:\[.*?\]|\{.*?\}|\(.*?\)|<.*?>|(.).*?\5)')
  | (?P<str>[nN]?'(?:[^']|'')*')
  | (?P<qid>"[^"]*")
  | (?P<num>\d+(?:\.(?!\.)\d*)?(?:[eE][+-]?\d+)?|\.\d+)
  | (?P<bind>:[^\W\d]\w*)
  | (?P<word>[^\W\d][\w$#]*)
  | (?P<op>:=|=>|\|\||<=|>=|<>|!=|\^=|~=|\.\.|\*\*|<<|>>)
  | (?P<ch>.)
""", re.S | re.X)


class Tok:
    __slots__ = ("kind", "text", "nl_before", "nl_after", "up", "unary")

    def __init__(self, kind, text):
        self.kind = kind
        self.text = text
        self.nl_before = False
        self.nl_after = False
        self.up = text.upper() if kind in ("word", "bind") else text
        self.unary = False


def tokenize(src):
    toks = []
    pending_nl = False
    pos = 0
    for m in TOKEN_RE.finditer(src):
        kind = m.lastgroup
        if kind == "qstr" or (kind is None):
            kind = "str"
        if m.group("qstr") is not None:
            kind = "str"
        text = m.group(0)
        if m.group("ws") is not None:
            if "\n" in text:
                pending_nl = True
                if toks:
                    toks[-1].nl_after = True
            continue
        if kind == "lcom":
            text = text.rstrip()
        t = Tok(kind if m.group("qstr") is None else "str", text)
        t.nl_before = pending_nl or not toks
        pending_nl = False
        toks.append(t)
    return toks


def is_kw(t, *names):
    return t is not None and t.kind == "word" and t.up in names


class Formatter:
    IND = "  "

    def __init__(self, toks, case_map=None):
        self.case_map = case_map or {}
        self.align_groups = []   # rangos (ini, fin) de listas de parametros
        self.decl_idx = set()    # lineas que son declaraciones de variables
        self.decl_flag = False
        self.toks = [t for t in toks]
        self.code = [t for t in toks if t.kind not in ("lcom", "bcom")]
        self.lines = []
        self.cur = []          # tokens de la linea actual (texto)
        self.cur_indent = 0
        self.blocks = []       # pila: decl, body, exc, when, if, loop, case
        self.parens = []       # pila: dict(kind=..)
        self.casex = 0         # CASE de expresion abiertos
        self.in_header = False
        self.stmt_start = True
        self.prev = None       # token anterior emitido (codigo o comentario)
        self.prev_code = None

    # -- utilidades de salida -------------------------------------------
    def depth(self):
        d = 0
        for b in self.blocks:
            d += 1
        return d

    def newline(self):
        if self.cur:
            if self.decl_flag:
                self.decl_idx.add(len(self.lines))
            self.lines.append(self.IND * self.cur_indent + "".join(self.cur).rstrip())
        self.cur = []
        self.fixed = False
        self.decl_flag = False

    def start_line(self, indent):
        if self.cur:
            self.newline()
        self.cur_indent = max(indent, 0)
        self.fixed = True

    def emit(self, text, space):
        if self.cur and space:
            self.cur.append(" ")
        self.cur.append(text)

    def next_code(self, i):
        for j in range(i + 1, len(self.toks)):
            if self.toks[j].kind not in ("lcom", "bcom"):
                return self.toks[j]
        return None

    def body_indent(self):
        return len(self.blocks) + len(self.parens)

    # -- espaciado --------------------------------------------------------
    def need_space(self, t):
        p = self.prev
        if p is None or not self.cur:
            return False
        if p.kind in ("lcom",):
            return False
        if t.text in (",", ";", ")", ".", "%", "@") or p.text in ("(", ".", "%", "@", "<<"):
            return False
        if t.text == ">>":
            return False
        if t.text == "(":
            if p.kind == "word" and p.up not in SPACE_BEFORE_PAREN:
                return False
            if p.kind in ("qid", "bind"):
                return False
            return True
        if p.kind == "ch" and p.text in "+-" and getattr(p, "unary", False):
            return False
        return True

    # -- formateo ---------------------------------------------------------
    def run(self):
        toks = self.toks
        n = len(toks)
        for i, t in enumerate(toks):
            if t.kind == "lcom":
                if (not t.nl_before and not self.cur and self.lines and self.prev is not None
                        and self.prev.kind not in ("lcom", "bcom") and "\n" not in self.lines[-1]):
                    # comentario al final de la linea anterior (p. ej. tras ';')
                    self.lines[-1] += " " + t.text
                    self.prev = t
                    continue
                if t.nl_before and self.cur:
                    self.start_line(self.body_indent())
                elif not self.cur:
                    self.cur_indent = self.body_indent()
                self.emit(t.text, bool(self.cur))
                self.prev = t
                self.start_line(self.body_indent())
                continue
            if t.kind == "bcom":
                if t.nl_before and self.cur:
                    self.start_line(self.body_indent())
                elif not self.cur:
                    self.cur_indent = self.body_indent()
                lines = t.text.split("\n")
                if len(lines) > 1:
                    pad = self.IND * self.cur_indent + " "
                    lines = [lines[0]] + [pad + l.strip() if l.strip() else "" for l in lines[1:]]
                self.emit("\n".join(lines), bool(self.cur))
                self.prev = t
                if t.nl_after:
                    self.start_line(self.body_indent())
                continue
            self.code_token(i, t)
        self.newline()
        self.align()
        return "\n".join(self.lines) + "\n"

    # -- alineacion de columnas -------------------------------------------
    def align_block(self, idxs, with_mode):
        rows = []
        for k in idxs:
            line = self.lines[k]
            if "\n" in line:
                continue
            body = line.lstrip(" ")
            ind = line[:len(line) - len(body)]
            if not body or body.startswith(("--", "/*", ")")):
                continue
            parts = body.split(" ", 1)
            if len(parts) < 2 or not re.match(r'^[\w$#"]+$', parts[0]):
                continue
            name, rest = parts
            mode = ""
            if with_mode:
                m = re.match(r"^((?:(?:IN|OUT|NOCOPY)\b ?)+)", rest)
                if m:
                    mode = m.group(1).strip()
                    rest = rest[m.end():].lstrip()
            rows.append((k, ind, name, mode, rest))
        if len(rows) < 2:
            return
        wn = max(len(r[2]) for r in rows)
        wm = max(len(r[3]) for r in rows)
        for k, ind, name, mode, rest in rows:
            col = name.ljust(wn) + " "
            if wm:
                col += mode.ljust(wm) + " "
            self.lines[k] = ind + col + rest

    def align(self):
        for a, b in self.align_groups:
            self.align_block(range(a, b + 1), True)
        grp = []
        for k in sorted(self.decl_idx):
            ind = len(self.lines[k]) - len(self.lines[k].lstrip(" "))
            if grp and (k != grp[-1][0] + 1 or ind != grp[-1][1]):
                self.align_block([g[0] for g in grp], False)
                grp = []
            grp.append((k, ind))
        if grp:
            self.align_block([g[0] for g in grp], False)

    def new_stmt_line(self, indent=None):
        self.start_line(self.body_indent() if indent is None else indent)
        self.stmt_start = True

    def code_token(self, i, t):
        u = t.up if t.kind == "word" else t.text
        nxt = self.next_code(i)
        in_paren = bool(self.parens)
        sql_paren = in_paren and self.parens[-1]["sql"]
        brk_ok = not in_paren or sql_paren
        if t.kind == "word":
            text = t.up if (t.up in KEYWORDS
                            and not (self.prev_code is not None and self.prev_code.text == ".")
                            and not (nxt is not None and nxt.text == ".")) else self.case_map.get(t.up, t.text)
        elif t.kind == "bind":
            text = t.text.upper()
        else:
            text = t.text
        after = None   # accion despues de emitir

        if t.kind == "word" and not in_paren and self.casex == 0:
            if u in ("PROCEDURE", "FUNCTION") or (u == "PACKAGE") or (u == "TRIGGER"):
                if self.stmt_start or self.in_header is False:
                    if self.stmt_start:
                        self.in_header = True
            if u in ("IS", "AS") and self.in_header:
                self.in_header = False
                self.emit_tok(t, text)
                self.blocks.append("decl")
                self.new_stmt_line()
                return
            if u == "DECLARE":
                self.new_stmt_line()
                self.emit_tok(t, text)
                self.blocks.append("decl")
                self.new_stmt_line()
                return
            if u == "BEGIN":
                if self.blocks and self.blocks[-1] == "decl":
                    self.blocks[-1] = "body"
                    self.new_stmt_line(self.body_indent() - 1)
                    self.emit_tok(t, text)
                else:
                    self.new_stmt_line()
                    self.emit_tok(t, text)
                    self.blocks.append("body")
                self.new_stmt_line()
                return
            if u == "EXCEPTION" and not (nxt is not None and nxt.text == ";") and \
                    self.blocks and self.blocks[-1] in ("body", "when", "exc"):
                while self.blocks and self.blocks[-1] == "when":
                    self.blocks.pop()
                self.blocks[-1] = "exc"
                self.new_stmt_line(self.body_indent() - 1)
                self.emit_tok(t, text)
                self.new_stmt_line()
                return
            if u == "WHEN" and self.stmt_start and self.blocks and \
                    self.blocks[-1] in ("exc", "when", "case", "casewhen"):
                if self.blocks[-1] in ("when", "casewhen"):
                    self.blocks.pop()
                self.new_stmt_line()
                self.emit_tok(t, text)
                self.blocks.append("when" if self.blocks[-1] == "exc" else "casewhen")
                self.stmt_start = False
                return
            if u == "ELSE" and self.blocks and self.blocks[-1] in ("casewhen", "case"):
                if self.blocks[-1] == "casewhen":
                    self.blocks.pop()
                self.new_stmt_line()
                self.emit_tok(t, text)
                self.blocks.append("casewhen")
                self.new_stmt_line()
                return
            if u == "CASE" and self.stmt_start:
                self.emit_tok(t, text)
                self.blocks.append("case")
                if nxt is not None and is_kw(nxt, "WHEN"):
                    self.new_stmt_line()
                else:
                    self.stmt_start = False
                return
            if u == "THEN":
                self.emit_tok(t, text)
                self.new_stmt_line()
                return
            if u == "IF" and self.stmt_start:
                self.emit_tok(t, text)
                self.blocks.append("if")
                self.stmt_start = False
                return
            if u in ("ELSIF", "ELSE") and self.blocks and self.blocks[-1] == "if":
                self.new_stmt_line(self.body_indent() - 1)
                self.emit_tok(t, text)
                if u == "ELSE":
                    self.new_stmt_line()
                else:
                    self.stmt_start = False
                return
            if u == "LOOP" and not (self.prev_code is not None and is_kw(self.prev_code, "END")):
                if self.stmt_start:
                    self.emit_tok(t, text)
                else:
                    self.emit_tok(t, text)
                self.blocks.append("loop")
                self.new_stmt_line()
                return
            if u == "END" and self.blocks:
                while self.blocks and self.blocks[-1] in ("when", "casewhen"):
                    self.blocks.pop()
                if self.blocks:
                    self.blocks.pop()
                self.new_stmt_line()
                self.emit_tok(t, text)
                self.stmt_start = False
                return
            if u in SQL_CLAUSES and not self.stmt_start and self.cur and \
                    not (u == "SET" and False):
                if u in ("FROM", "WHERE", "INTO", "ORDER", "GROUP", "HAVING", "UNION",
                         "MINUS", "INTERSECT", "VALUES", "RETURNING") and self.in_sql():
                    self.start_line(self.body_indent() + 1)
            if u in ("AND", "OR") and self.in_sql_or_cond():
                self.start_line(self.body_indent() + 1)
        elif t.kind == "word" and sql_paren:
            if u in ("FROM", "WHERE", "INTO", "ORDER", "GROUP", "HAVING", "UNION",
                     "MINUS", "INTERSECT", "AND", "OR") and self.cur:
                self.start_line(self.body_indent())

        if t.kind == "word" and u == "CASE" and not self.stmt_start:
            self.casex += 1
        elif t.kind == "word" and u == "END" and self.casex > 0:
            self.casex -= 1

        if t.text == "(":
            self.emit_tok(t, text)
            hdr = self.in_header and not in_paren
            rec = self.prev_kw_before(i, "RECORD")
            sql = nxt is not None and is_kw(nxt, "SELECT", "WITH")
            self.parens.append({"sql": sql, "list": hdr or rec})
            if (hdr or rec) and nxt is not None and nxt.text != ")":
                self.start_line(self.body_indent())
                self.parens[-1]["start"] = len(self.lines)
            return
        if t.text == ")":
            p = self.parens.pop() if self.parens else {}
            self.emit_tok(t, text)
            if "start" in p:
                self.align_groups.append((p["start"], len(self.lines)))
            return
        if t.text == ",":
            self.emit_tok(t, text)
            if self.parens and self.parens[-1]["list"]:
                self.start_line(self.body_indent())
            return
        if t.text == ";":
            self.emit_tok(t, text)
            if not self.parens:
                if self.in_header:
                    self.in_header = False   # declaracion forward
                self.casex = 0
                self.new_stmt_line()
            return
        if t.text == ">>" and not in_paren:
            self.emit_tok(t, text)
            self.new_stmt_line()
            return
        if t.text == "<<" and not in_paren:
            self.new_stmt_line()
        self.emit_tok(t, text)
        self.stmt_start = False

    def prev_kw_before(self, i, kw):
        for j in range(i - 1, -1, -1):
            if self.toks[j].kind in ("lcom", "bcom"):
                continue
            return is_kw(self.toks[j], kw)
        return False

    def in_sql(self):
        # Hay un SELECT/INSERT/UPDATE/DELETE/MERGE/FETCH/OPEN en la sentencia actual
        return self.sql_stmt

    def in_sql_or_cond(self):
        return self.sql_stmt and "WHERE" in self.sql_seen

    def emit_tok(self, t, text):
        if self.stmt_start:
            self.sql_stmt = False
            self.sql_seen = set()
            if (t.kind == "word" and not self.parens and self.blocks
                    and self.blocks[-1] == "decl" and t.up not in DECL_SKIP):
                self.decl_flag = True
        if t.kind == "word" and t.up in ("SELECT", "INSERT", "UPDATE", "DELETE", "MERGE"):
            self.sql_stmt = True
        if t.kind == "word" and t.up in ("WHERE", "HAVING", "ON"):
            self.sql_seen.add("WHERE")
        if t.kind == "word" and t.up in ("FROM", "ORDER", "GROUP", "UNION", "MINUS", "INTERSECT"):
            self.sql_seen.discard("WHERE") if t.up != "FROM" else None
        if t.text in ("+", "-"):
            p = self.prev_code
            t.unary = p is None or (p.kind in ("op", "ch") and p.text not in (")",)) or \
                (p.kind == "word" and p.up in KEYWORDS and p.up not in ("NULL", "TRUE", "FALSE"))
        if not self.cur and not self.fixed:
            self.cur_indent = self.body_indent()
        self.emit(text, self.need_space(t))
        self.prev = t
        self.prev_code = t
        self.stmt_start = False

    sql_stmt = False
    sql_seen = set()
    fixed = False


def norm_tokens(toks):
    out = []
    for t in toks:
        if t.kind in ("word", "bind"):
            out.append(t.up)
        elif t.kind == "bcom":
            out.append(" ".join(t.text.split()))
        elif t.kind == "lcom":
            out.append(t.text.rstrip())
        else:
            out.append(t.text)
    return out


def build_case_map(dirs):
    """Para cada identificador elige la escritura mas usada en todos los .sql de
    las carpetas, asi DEV y PROD usan la misma (p. ej. pSecuencia)."""
    from collections import Counter, defaultdict
    cnt = defaultdict(Counter)
    for d in dirs:
        for root, _, files in os.walk(d):
            for f in files:
                if f.lower().endswith(".sql"):
                    for t in tokenize(read(os.path.join(root, f))[0]):
                        if t.kind == "word" and t.up not in KEYWORDS:
                            cnt[t.up][t.text] += 1
    case_map = {}
    for up, c in cnt.items():
        best = max(c.items(), key=lambda kv: (kv[1], kv[0] != kv[0].lower(), kv[0] != kv[0].upper()))
        case_map[up] = best[0]
    return case_map


def format_src(src, case_map=None):
    """Devuelve el PL/SQL en formato canonico. Lanza ValueError si cambiaria tokens."""
    src = src.replace("\r\n", "\n")
    toks = tokenize(src)
    res = Formatter(toks, case_map or {}).run()
    if norm_tokens(tokenize(res)) != norm_tokens(toks):
        raise ValueError("la secuencia de tokens cambio")
    return res


def read(path):
    """Lee un archivo como UTF-8 o, si no lo es, como cp1252. Devuelve (texto, codificacion)."""
    raw = open(path, "rb").read()
    for enc in ("utf-8", "cp1252"):
        try:
            return raw.decode(enc), enc
        except UnicodeDecodeError:
            pass
    return raw.decode("latin-1"), "latin-1"


def format_dir(src_dir, dst_dir, case_map=None, log=print):
    """Copia src_dir en dst_dir formateando los .sql (el resto se copia tal cual).
    Si un .sql no se puede formatear se copia sin cambios. Devuelve (ok, fallidos)."""
    ok = fail = 0
    for root, _, files in os.walk(src_dir):
        rel = os.path.relpath(root, src_dir)
        out_root = os.path.join(dst_dir, rel)
        os.makedirs(out_root, exist_ok=True)
        for f in files:
            sp = os.path.join(root, f)
            dp = os.path.join(out_root, f)
            if not f.lower().endswith(".sql"):
                shutil.copy2(sp, dp)
                continue
            text, enc = read(sp)
            try:
                res = format_src(text, case_map)
                ok += 1
            except Exception as e:  # deja el original si algo falla
                log(f"  ERROR {sp}: {e}")
                res = text
                fail += 1
            with open(dp, "w", encoding=enc, newline="\n") as fh:
                fh.write(res)
    log(f"{src_dir} -> {dst_dir}: {ok} formateados, {fail} con error")
    return ok, fail

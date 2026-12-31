# Contribuir a fmbPilot

> **English:** issues and pull requests are welcome in Spanish or English. Never include Oracle
> software or confidential modules.

## Errores e ideas

Abra un [issue](https://github.com/rmatamoros/fmbPilot/issues/new/choose). Para una falla de
seguridad siga la [política de seguridad](SECURITY.md). Antes de un cambio grande, proponga la idea
en un issue.

## Qué no debe publicar

- Bibliotecas de Oracle, como `frmjdapi.jar`, ni la carpeta `dist/`.
- Módulos `.fmb`, `.pll` o `.mmb` de su empresa, contraseñas o cadenas de conexión.

## Preparar el cambio

1. Haga un fork y cree una rama a partir de `main`.
2. Lea la [arquitectura](docs/arquitectura.md): explica cada parte y las decisiones que conviene
   mantener.
3. Ejecute las pruebas. Requieren Python 3.8 o superior con `tkinter`; no necesitan Forms:

   ```
   cd python
   python -m unittest discover -s tests -t .
   ```

4. Si cambió el código Java, compile con `instalar.bat` y pruebe en Windows con copias de una forma y
   de una librería. No hay pruebas automáticas de esa parte.
5. Si cambió un comando, actualice [docs/comandos.md](docs/comandos.md).

## Pull request

Explique qué cambia, por qué y cómo lo probó. Cada cambio externo se revisa antes de fusionarlo. Al
contribuir acepta que su aporte se distribuya con la [licencia Apache 2.0](LICENSE) y seguir el
[código de conducta](CODE_OF_CONDUCT.md).

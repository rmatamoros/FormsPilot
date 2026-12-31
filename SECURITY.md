# Seguridad

> **English:** report vulnerabilities privately to fmbpilot@gmail.com, in Spanish or English. Do not
> open a public issue, and do not send Forms modules, passwords or confidential code.

## Versiones con soporte

Las correcciones de seguridad se publican en la última versión de
[Releases](https://github.com/rmatamoros/fmbPilot/releases/latest).

## Reportar una vulnerabilidad

No abra un issue público. Escriba a [fmbpilot@gmail.com](mailto:fmbpilot@gmail.com) e indique:

- la versión de fmbPilot (`formstool.exe --version`) y la de Oracle Forms;
- los pasos para reproducir el problema y qué permite hacer.

No envíe módulos `.fmb` o `.pll`, contraseñas ni código confidencial. Si hace falta un ejemplo, use
uno inventado.

Los errores que no afectan la seguridad van en
[Issues](https://github.com/rmatamoros/fmbPilot/issues).

## Comprobar el instalador

A partir de la primera versión posterior a la 1.2.0, cada `fmbPilotInstaller.exe` tendrá una
certificación de procedencia de GitHub, que demuestra que lo construyó el workflow de este
repositorio. Con [GitHub CLI](https://cli.github.com/), en la carpeta de la descarga:

```bat
gh attestation verify fmbPilotInstaller.exe --repo rmatamoros/fmbPilot
```

La certificación no es una firma de código: Windows puede seguir mostrando su advertencia. Las
versiones 1.2.0 y anteriores no la tienen.

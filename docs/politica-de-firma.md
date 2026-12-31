# Política de firma de código

> **English:** code signing policy for fmbPilot. Releases are not signed yet; an application to
> SignPath Foundation is being prepared. See the privacy statement below.

**Estado:** los ejecutables publicados todavía no están firmados. Se prepara la solicitud a
[SignPath Foundation](https://signpath.org/), que ofrece firma gratuita a proyectos de código
abierto. Esta página se actualizará cuando se apruebe.

## Qué se firmará

Solo los ejecutables construidos con el código de este repositorio por el workflow
[Windows installer](../.github/workflows/windows-release.yml): `fmbPilotInstaller.exe` y el
`formstool.exe` que incluye. No se firmarán archivos construidos en equipos personales ni software
de Oracle, que fmbPilot no distribuye.

Cada ejecutable indica el producto (`fmbPilot`) y su versión, que debe coincidir con el tag del
release.

Mientras tanto, los instaladores posteriores a la versión 1.2.0 llevarán una certificación de
procedencia de GitHub. [SECURITY.md](../SECURITY.md#comprobar-el-instalador) explica cómo comprobarla.

## Responsables

| Rol | Responsable |
|-----|-------------|
| Autor (*author*): modifica el código | [rmatamoros](https://github.com/rmatamoros) |
| Revisor (*reviewer*): revisa los cambios de terceros | [rmatamoros](https://github.com/rmatamoros) |
| Aprobador (*approver*): autoriza cada firma | [rmatamoros](https://github.com/rmatamoros) |

Todos los cambios externos se revisan en un pull request. Cada firma se aprobará manualmente. Los
responsables deben usar verificación en dos pasos en GitHub y en SignPath.

## Privacidad

This program will not transfer any information to other networked systems unless specifically
requested by the user or the person installing or operating it.

fmbPilot no recopila datos de uso. Solo se conecta a la red en estos casos:

- **Al instalar:** descarga de GitHub las fuentes de la versión. GitHub recibe los datos habituales
  de una descarga, como la dirección IP, según su
  [declaración de privacidad](https://docs.github.com/site-policy/privacy-policies/github-privacy-statement).
- **`deploy`:** envía el módulo al servidor que usted configure.
- **Al compilar:** se conecta a la base de datos que usted indique.

## Cambios en el equipo

El instalador copia los archivos en la carpeta elegida y agrega fmbPilot a **Aplicaciones
instaladas** de Windows, para el usuario actual. No modifica el `PATH` ni otras variables de entorno.
Para quitarlo, use esa lista o ejecute `desinstalar.bat` en la carpeta de instalación.

## Reportar un problema

Si cree que un ejecutable incumple esta política, abra un
[issue](https://github.com/rmatamoros/fmbPilot/issues).

import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from formstool import jar


class JarTest(unittest.TestCase):
    def test_run_desactiva_proveedores_de_accesibilidad_de_java(self):
        with patch.object(jar, "java_exe", return_value="java"), \
                patch.object(jar, "jar_path", return_value=Path("forms.jar")), \
                patch.object(jar.subprocess, "call", return_value=0) as call:
            self.assertEqual(jar.run(["deploy", "form.fmb"]), 0)

        self.assertEqual(
            call.call_args.args[0],
            ["java", "-Djavax.accessibility.assistive_technologies=", "-jar",
             "forms.jar", "deploy", "form.fmb"],
        )

    def test_extract_parallel_desactiva_proveedores_de_accesibilidad_de_java(self):
        with tempfile.TemporaryDirectory() as temp_dir:
            folder = Path(temp_dir, "forms")
            folder.mkdir()
            (folder / "test.fmb").touch()
            process = unittest.mock.Mock()
            process.poll.return_value = 0

            with patch.object(jar, "java_exe", return_value="java"), \
                    patch.object(jar, "jar_path", return_value=Path("forms.jar")), \
                    patch.object(jar.subprocess, "Popen", return_value=process) as popen:
                self.assertEqual(jar.extract_parallel([folder]), 0)

        self.assertEqual(
            popen.call_args.args[0],
            ["java", "-Djavax.accessibility.assistive_technologies=", "-jar", "forms.jar"],
        )


if __name__ == "__main__":
    unittest.main()

"""Os executáveis guardados no repositório têm de corresponder ao código."""
import hashlib
import subprocess
import unittest
from pathlib import Path

RAIZ = Path(__file__).resolve().parent.parent


class Binarios(unittest.TestCase):
    def fontes(self, *pastas):
        return subprocess.run([RAIZ / "rust/fontes.sh", *pastas], capture_output=True, text=True, check=True).stdout

    def test_servidor_compilado_depois_da_ultima_mudanca(self):
        self.assertEqual((RAIZ / "bin/FONTES").read_text(), self.fontes("servidor"), "correr rust/compilar-servidor.sh")
        soma, nome = (RAIZ / "bin/SHA256SUMS").read_text().split()
        self.assertEqual(hashlib.sha256((RAIZ / "bin" / nome).read_bytes()).hexdigest(), soma)

    def test_biblioteca_android_compilada_depois_da_ultima_mudanca(self):
        libs = RAIZ / "android/app/src/main/jniLibs"
        self.assertEqual((libs / "FONTES").read_text(), self.fontes("nucleo", "android"), "correr rust/compilar-android.sh")
        for abi in ("arm64-v8a", "armeabi-v7a", "x86_64"):
            self.assertTrue((libs / abi / "libbigorna.so").is_file(), abi)


if __name__ == "__main__":
    unittest.main()

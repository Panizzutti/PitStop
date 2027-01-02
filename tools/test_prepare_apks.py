from contextlib import redirect_stdout
from io import StringIO
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch
from zipfile import ZIP_DEFLATED, ZIP_STORED, ZipFile

from prepare_apks import prepare, TARGETS
from update_manifest import publish


class ReleasePackagesTest(unittest.TestCase):
    def setUp(self):
        tmp = TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        self.root = Path(tmp.name)
        self.original = self.root / "unsigned.apk"
        self.parts = self.root / "build"
        self.embedded = {"AndroidManifest.xml", "classes.dex", "resources.arsc", "res/raw/demo.ogg"}
        with ZipFile(self.original, "w") as archive:
            for name in sorted(self.embedded):
                method = ZIP_DEFLATED if name.endswith(".xml") else ZIP_STORED
                archive.writestr(name, ("data " + name).encode(), method)
            for cpu in ("armeabi-v7a", "arm64-v8a", "x86", "x86_64"):
                libs = ["maplibre", "mlkit_google_ocr_pipeline"]
                if "64" in cpu:
                    libs.extend(["onnxruntime", "onnxruntime4j_jni", "litertlm_jni"])
                for lib in libs:
                    archive.writestr(f"lib/{cpu}/lib{lib}.so", cpu.encode(), ZIP_DEFLATED)
        output = redirect_stdout(StringIO())
        output.__enter__()
        self.addCleanup(output.__exit__, None, None, None)

    @patch("update_manifest.read_info")
    def test_default_release_uses_only_arm64_and_preserves_older_channels(self, reader):
        prepare(self.original, self.parts)
        self.assertEqual(["arm64-v8a"], [p.name for p in self.parts.iterdir()])
        (self.parts / "arm64-v8a" / "gradle.apk").rename(self.root / "PitStop.apk")
        reader.return_value = self.info()
        previous = self.root / "x86" / "update.json"
        previous.parent.mkdir()
        previous.write_text("unchanged")
        publish(self.root, False, ["Uno", "One"])
        publish(self.root, True, [])
        self.assertEqual("unchanged", previous.read_text())
        self.assertEqual(2, reader.call_count)

    def test_exact_native_sets_with_unmodified_resources(self):
        prepare(self.original, self.parts, all_abis=True)
        with ZipFile(self.original) as source:
            for target, abis in TARGETS.items():
                with self.subTest(target=target), ZipFile(self.parts / target / "gradle.apk") as apk:
                    self.assertEqual(self.embedded, {p for p in apk.namelist() if not p.startswith("lib/")})
                    self.assertEqual(abis, {p.split("/")[1] for p in apk.namelist() if p.startswith("lib/")})
                    for item in apk.infolist():
                        self.assertEqual(source.read(item.filename), apk.read(item))
                        self.assertEqual(source.getinfo(item.filename).compress_type, item.compress_type)
        with self.assertRaises(FileExistsError):
            prepare(self.original, self.parts, all_abis=True)

    def test_reject_signed_input_and_unknown_native_code(self):
        with ZipFile(self.original, "a") as apk:
            apk.writestr("META-INF/CERT.SF", b"sample")
        with self.assertRaisesRegex(ValueError, "unsigned"):
            prepare(self.original, self.parts, all_abis=True)
        with ZipFile(self.original, "a") as apk:
            apk.writestr("lib/unknown/libextra.so", b"x")
        with self.assertRaisesRegex(ValueError, "Unexpected native"):
            prepare(self.original, self.parts, all_abis=True)
        self.assertFalse(self.parts.exists())

    def stage_packages(self):
        prepare(self.original, self.parts, all_abis=True)
        for target in TARGETS:
            dest = self.root if target == "arm64-v8a" else self.root / target
            dest.mkdir(exist_ok=True)
            (self.parts / target / "gradle.apk").rename(dest / "PitStop.apk")

    @staticmethod
    def info(code=15):
        return dict(versionCode=code, versionName="1.7.2", minSdk=26, sha256="a" * 64, bytes=123)

    @patch("update_manifest.read_info")
    def test_shared_release_and_consistent_notes(self, reader):
        self.stage_packages()
        reader.side_effect = [self.info(), self.info(), self.info(14)]
        with self.assertRaisesRegex(ValueError, "same release"):
            publish(self.root, False, ["Uno", "One"], all_abis=True)
        self.assertFalse((self.root / "update.json").exists())
        reader.side_effect = None
        reader.return_value = self.info()
        publish(self.root, False, ["Uno", "One"], all_abis=True)
        publish(self.root, True, [], all_abis=True)
        path = self.root / "x86" / "update.json"
        path.write_text(path.read_text().replace("Uno", "Due"))
        with self.assertRaisesRegex(ValueError, "disagree"):
            publish(self.root, True, [], all_abis=True)
        reader.return_value = dict(self.info(), sha256="b" * 64)
        with self.assertRaisesRegex(ValueError, "increase"):
            publish(self.root, False, ["Due", "Two"])

    @patch("update_manifest.read_info")
    def test_wrong_package_in_compatible_manifest(self, reader):
        self.stage_packages()
        reader.return_value = self.info()
        (self.root / "x86" / "PitStop.apk").write_bytes((self.root / "PitStop.apk").read_bytes())
        with self.assertRaisesRegex(ValueError, "Expected"):
            publish(self.root, False, ["Uno", "One"], all_abis=True)
        self.assertFalse((self.root / "update.json").exists())


if __name__ == "__main__":
    unittest.main()

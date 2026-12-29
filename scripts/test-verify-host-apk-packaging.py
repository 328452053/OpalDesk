#!/usr/bin/env python3
"""Cover single- and multi-DEX release packaging invariants."""
import importlib.util
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from zipfile import ZIP_DEFLATED, ZIP_STORED, ZipFile


spec = importlib.util.spec_from_file_location("host_packaging", Path(__file__).with_name("verify-host-apk-packaging.py"))
verifier = importlib.util.module_from_spec(spec)
spec.loader.exec_module(verifier)


class HostPackagingTest(unittest.TestCase):
    def verify(self, entries):
        with TemporaryDirectory() as folder:
            apk = Path(folder) / "host.apk"
            with ZipFile(apk, "w") as archive:
                for name, method in entries:
                    archive.writestr(name, b"test", compress_type=method)
            return verifier.verify_methods(apk)

    def test_multidex_and_nested_asset(self):
        self.assertEqual(self.verify([("classes.dex", ZIP_DEFLATED), ("classes2.dex", ZIP_DEFLATED),
                                      ("assets/plugin/classes.dex", ZIP_STORED), ("resources.arsc", ZIP_STORED)]), 2)

    def test_rejects_uncompressed_primary_or_secondary_dex(self):
        for name in ["classes.dex", "classes2.dex"]:
            with self.subTest(name=name), self.assertRaisesRegex(ValueError, name):
                self.verify([("classes.dex", ZIP_STORED if name == "classes.dex" else ZIP_DEFLATED),
                             ("classes2.dex", ZIP_STORED), ("resources.arsc", ZIP_STORED)])

    def test_rejects_missing_primary_or_resource_table(self):
        for entries in [[("classes2.dex", ZIP_DEFLATED)], [("classes.dex", ZIP_DEFLATED)]]:
            with self.subTest(entries=entries), self.assertRaisesRegex(ValueError, "missing"):
                self.verify(entries)

    def test_rejects_compressed_resource_table(self):
        with self.assertRaisesRegex(ValueError, "resources.arsc"):
            self.verify([("classes.dex", ZIP_DEFLATED), ("resources.arsc", ZIP_DEFLATED)])


if __name__ == "__main__":
    unittest.main()

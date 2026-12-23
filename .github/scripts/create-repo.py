"""Build the published Mihon repository index from built APKs and build source metadata."""

import json
import shutil
from pathlib import Path

ARTIFACTS_DIR = Path.home() / "apk-artifacts"
REPO_DIR = Path("repo")
REPO_APK_DIR = REPO_DIR / "apk"
REPO_ICON_DIR = REPO_DIR / "icon"
SOURCE_DIR = Path(__file__).resolve().parents[2]
EXPECTED_SOURCES_FILE = Path(__file__).resolve().with_name("expected-sources.json")

PACKAGE_PREFIX = "eu.kanade.tachiyomi.extension."
ICON_RELATIVE_PATH = "res/mipmap-xxxhdpi/ic_launcher.png"
EXTENSION_LIB_VERSION = "1.6"
CONTENT_WARNING_NSFW = 3

REPO_META = {
    "index_v2": None,
    "meta": {
        "name": "ShatExtension",
        "website": "https://github.com/Dat-Ngu/ShatExtension",
        "signingKeyFingerprint": "0dc0d6b5d6399ab562c7c5f8ea31f702e254172a6044d194d33905ef68a80b0b",
    },
}


def load_source_infos() -> list[dict]:
    """Load every keiyoushi-source-info.json emitted by assembleRelease."""
    infos = []
    for info_file in sorted(ARTIFACTS_DIR.glob("**/keiyoushi-source-info.json")):
        with info_file.open(encoding="utf-8") as file:
            infos.append(json.load(file))
    if not infos:
        raise SystemExit(f"No keiyoushi-source-info.json found under {ARTIFACTS_DIR}")
    packages = [info["packageName"] for info in infos]
    if len(packages) != len(set(packages)):
        raise SystemExit(f"Duplicate extension packages in build artifacts: {packages}")
    return infos


def validate_source_infos(infos: list[dict]) -> None:
    """Fail the publish when built extension metadata drifts from the golden source set."""
    with EXPECTED_SOURCES_FILE.open(encoding="utf-8") as file:
        expected = json.load(file)

    info_by_package = {info["packageName"]: info for info in infos}
    if set(info_by_package) != set(expected):
        raise SystemExit(
            "Extension package set mismatch: "
            f"expected {sorted(expected)}, got {sorted(info_by_package)}",
        )

    for package, expected_extension in expected.items():
        info = info_by_package[package]
        if info["name"] != expected_extension["name"]:
            raise SystemExit(f"{package}: expected name {expected_extension['name']!r}, got {info['name']!r}")
        if info["extensionLib"] != EXTENSION_LIB_VERSION:
            raise SystemExit(
                f"{package}: expected extensionLib {EXTENSION_LIB_VERSION!r}, got {info['extensionLib']!r}",
            )
        if not info["versionName"].startswith(f"{EXTENSION_LIB_VERSION}."):
            raise SystemExit(f"{package}: versionName {info['versionName']!r} does not start with 1.6.")
        if info["contentWarning"] != CONTENT_WARNING_NSFW:
            raise SystemExit(f"{package}: expected NSFW contentWarning {CONTENT_WARNING_NSFW}, got {info['contentWarning']}")

        got_sources = sorted((source["name"], source["lang"], int(source["id"])) for source in info["sources"])
        expected_sources = sorted((name, lang, int(source_id)) for name, lang, source_id in expected_extension["sources"])
        if got_sources != expected_sources:
            raise SystemExit(
                f"{package}: source metadata changed. Expected {expected_sources}, got {got_sources}",
            )


def build_index_entry(info: dict) -> dict:
    """Convert one extension's metadata into a legacy index entry and copy its icon."""
    package = info["packageName"]
    if not package.startswith(PACKAGE_PREFIX):
        raise SystemExit(f"Unexpected extension package {package!r}")
    suffix = package.removeprefix(PACKAGE_PREFIX)
    version_name = info["versionName"]
    apk_name = f"tachiyomi-{suffix}-v{version_name}.apk"
    if not (REPO_APK_DIR / apk_name).is_file():
        raise SystemExit(f"{package}: missing built APK {apk_name} in {REPO_APK_DIR}")

    module_path = SOURCE_DIR / "src" / Path(*info["module"].split(".")) / ICON_RELATIVE_PATH
    if not module_path.is_file():
        raise SystemExit(f"{package}: missing icon source {module_path}")
    shutil.copyfile(module_path, REPO_ICON_DIR / f"{package}.png")

    source_langs = {source["lang"] for source in info["sources"]}
    language = next(iter(source_langs)) if len(source_langs) == 1 else "all"

    return {
        "name": f"Tachiyomi: {info['name']}",
        "pkg": package,
        "apk": apk_name,
        "lang": language,
        "code": int(info["versionCode"]),
        "version": version_name,
        "nsfw": 0 if info["contentWarning"] == 1 else 1,
        "sources": [
            {
                "name": source["name"],
                "lang": source["lang"],
                "id": int(source["id"]),
                "baseUrl": source["baseUrl"],
            }
            for source in info["sources"]
        ],
    }


def main() -> None:
    """Validate build metadata and write index.min.json, repo.json, APKs and icons."""
    infos = load_source_infos()
    validate_source_infos(infos)

    REPO_ICON_DIR.mkdir(parents=True, exist_ok=True)
    index_data = [build_index_entry(info) for info in sorted(infos, key=lambda item: item["packageName"])]

    with REPO_DIR.joinpath("index.min.json").open("w", encoding="utf-8") as index_file:
        json.dump(index_data, index_file, ensure_ascii=False, separators=(",", ":"))

    with REPO_DIR.joinpath("repo.json").open("w", encoding="utf-8") as repo_file:
        json.dump(REPO_META, repo_file, ensure_ascii=False)


if __name__ == "__main__":
    main()

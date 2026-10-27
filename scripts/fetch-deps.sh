#!/usr/bin/env bash
# Fetches the pinned upstream mod jars and unpacks the nested jars needed for
# compilation.
#
# Why pinned URLs instead of Maven coordinates:
#   Create Aeronautics and Sable are not published to any Maven repository.
#   Their release jars are the only stable artifacts. We download, verify and
#   unpack them; nothing is redistributed by this repository.
set -euo pipefail

cd "$(dirname "$0")/.."
mkdir -p libs/mods libs/compile

fetch() {
    local url="$1" out="$2" sha="$3"
    if [ -f "$out" ] && echo "$sha  $out" | sha256sum -c --status; then
        echo "ok      $out"
        return
    fi
    echo "fetch   $out"
    curl -fL --retry 3 --retry-delay 2 -o "$out.part" "$url"
    echo "$sha  $out.part" | sha256sum -c --status
    mv "$out.part" "$out"
}

# Create 6.0.10 (Modrinth version UjX6dr61)
fetch "https://cdn.modrinth.com/data/LNytGWDc/versions/UjX6dr61/create-1.21.1-6.0.10.jar" \
      "libs/mods/create.jar" \
      "ef87fe5709f1ba1f5b8bb20a2925b5afb4669e178fd6d8bf10c167759eefe37a"

# Sable 2.0.4 (Modrinth version bMSNCogw)
fetch "https://cdn.modrinth.com/data/T9PomCSv/versions/bMSNCogw/sable-neoforge-1.21.1-2.0.4.jar" \
      "libs/mods/sable.jar" \
      "06f34fe28749de185b318b8ed2e046e8a5ffad20c20bdf433a06e0267af6870b"

# Create Aeronautics 1.3.2 bundled jar (Modrinth version 44pLdPGg)
fetch "https://cdn.modrinth.com/data/oWaK0Q19/versions/44pLdPGg/create-aeronautics-bundled-1.21.1-1.3.2.jar" \
      "libs/mods/create-aeronautics-bundled.jar" \
      "a3f330d4757640f8715d991a43eedb826e4d0e51558d859c843ae6693bd35f1e"

# Unpack every META-INF/jarjar/*.jar into libs/compile. These are compile-time
# only: at runtime FML loads the same nested jars from libs/mods.
python - <<'PY'
import os, zipfile

out = "libs/compile"
os.makedirs(out, exist_ok=True)
for jar in ("libs/mods/create.jar",
            "libs/mods/sable.jar",
            "libs/mods/create-aeronautics-bundled.jar"):
    with zipfile.ZipFile(jar) as z:
        for name in z.namelist():
            if name.startswith("META-INF/jarjar/") and name.endswith(".jar"):
                target = os.path.join(out, os.path.basename(name))
                with open(target, "wb") as f:
                    f.write(z.read(name))
                print("unpack  " + target)
PY

echo "Done. Now run ./gradlew build"

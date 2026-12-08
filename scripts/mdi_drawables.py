"""Turn Material Design Icons (@mdi/svg) into Android VectorDrawables.

Usage: python3 -I scripts/mdi_drawables.py <mdi svg dir> app/src/main/res/drawable name...
Each icon becomes mdi_<name>.xml (dashes become underscores); use it with
painterResource(R.drawable.mdi_<name>). Get the package with `npm pack @mdi/svg`.
"""
import os
import re
import sys


def main():
    src, out, names = sys.argv[1], sys.argv[2], sys.argv[3:]
    os.makedirs(out, exist_ok=True)
    for name in names:
        svg = open(os.path.join(src, f"{name}.svg")).read()
        paths = re.findall(r'<path d="([^"]+)"', svg)
        assert len(paths) == 1, f"{name}: expected one path, found {len(paths)}"
        target = os.path.join(out, f"mdi_{name.replace('-', '_')}.xml")
        with open(target, "w") as f:
            f.write(
                '<?xml version="1.0" encoding="utf-8"?>\n'
                f"<!-- Material Design Icons: {name} (Pictogrammers, Apache 2.0) -->\n"
                '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
                '    android:width="24dp"\n'
                '    android:height="24dp"\n'
                '    android:viewportWidth="24"\n'
                '    android:viewportHeight="24">\n'
                f'    <path android:fillColor="#FF000000" android:pathData="{paths[0]}" />\n'
                "</vector>\n"
            )
        print("ok", name)


main()

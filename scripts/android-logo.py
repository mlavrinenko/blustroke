"""Split the README logo into a launcher background and a tintable Android vector."""

import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path


# Accept only the SVG features we translate, so an unsupported edit fails the build.
def require(condition):
    if not condition:
        raise ValueError("Expected a 48-unit logo with a solid background and a group of stroked paths")


def generate(source, output):
    svg = ET.parse(source).getroot()
    ns = "{http://www.w3.org/2000/svg}"
    require(svg.tag == ns + "svg" and len(svg) == 3)
    require(svg.attrib == {"viewBox": "0 0 48 48", "width": "48", "height": "48"})
    title, paper, ink = svg
    require(title.tag == ns + "title" and paper.tag == ns + "rect" and ink.tag == ns + "g")
    require(paper.get("width") == paper.get("height") == "48" and not len(paper))
    require(set(paper.attrib) <= {"width", "height", "rx", "fill"})
    require(len(ink) and ink.get("fill") == "none")
    require(set(ink.attrib) == {"fill", "stroke", "stroke-width", "stroke-linecap", "stroke-linejoin"})
    for color in (paper.get("fill"), ink.get("stroke")):
        require(re.fullmatch(r"#[0-9a-fA-F]{6}", color or ""))

    colors = ET.Element("resources")
    ET.SubElement(colors, "color", name="icon_paper").text = paper.get("fill")
    vector = ET.Element("vector", {
        "xmlns:android": "http://schemas.android.com/apk/res/android",
        "android:width": "48dp", "android:height": "48dp",
        "android:viewportWidth": "48", "android:viewportHeight": "48",
    })
    for path in ink:
        require(path.tag == ns + "path" and path.keys() == ["d"] and not len(path))
        ET.SubElement(vector, "path", {
            "android:pathData": path.get("d"),
            "android:strokeColor": ink.get("stroke"),
            "android:strokeWidth": ink.get("stroke-width"),
            "android:strokeLineCap": ink.get("stroke-linecap"),
            "android:strokeLineJoin": ink.get("stroke-linejoin"),
        })
    for folder, root in (("drawable", vector), ("values", colors)):
        dest = output / folder / "blustroke_mark.xml"
        dest.parent.mkdir(parents=True, exist_ok=True)
        ET.indent(root)
        ET.ElementTree(root).write(dest, encoding="utf-8")


if __name__ == "__main__":
    generate(Path(sys.argv[1]), Path(sys.argv[2]))

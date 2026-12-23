#!/usr/bin/env python3
"""The mark pressed into the covers the app draws itself. Usage: cover_mark.py <repo> <out.png>.
Draws branding/android.py's small mark (seven pages, book, roots) as a relief on bookeffect1.png."""
import io, re, subprocess, sys, tempfile, os
from PIL import Image
repo, out = sys.argv[1:3]
xml = open(f"{repo}/app/src/main/res/drawable/ic_notification_yggdrasil.xml").read()
shapes = "".join(
    f'<path d="{m[1]}" ' + (f'fill="none" stroke="#000" stroke-width="{w[1]}" stroke-linecap="round"/>' if (w := re.search(r'strokeWidth="([\d.]+)"', m[0])) else 'fill="#000"/>')
    for m in re.finditer(r'<path\s+android:pathData="([^"]+)"[^>]*/>', xml))
base = Image.open(f"{repo}/app/src/main/res/drawable-xxhdpi/bookeffect1.png").convert("RGBA")
W, H = base.size
wide = 330
svg = f'''<svg xmlns="http://www.w3.org/2000/svg" width="{W}" height="{H}"><defs>
<filter id="press" x="-20%" y="-20%" width="140%" height="140%" color-interpolation-filters="sRGB">
<feComponentTransfer in="SourceAlpha" result="hole"><feFuncA type="linear" slope="-1" intercept="1"/></feComponentTransfer>
<feGaussianBlur in="hole" stdDeviation="1.1" result="soft"/><feOffset in="soft" dx="0.5" dy="0.9" result="off"/>
<feFlood flood-color="#000" flood-opacity=".26"/><feComposite in2="off" operator="in"/><feComposite in2="SourceAlpha" operator="in" result="dark"/>
<feFlood flood-color="#000" flood-opacity=".05"/><feComposite in2="SourceAlpha" operator="in" result="floor"/>
<feGaussianBlur in="SourceAlpha" stdDeviation=".35"/><feOffset dx=".15" dy=".55" result="lower"/>
<feFlood flood-color="#fff" flood-opacity=".22"/><feComposite in2="lower" operator="in"/><feComposite in2="SourceAlpha" operator="out" result="edge"/>
<feMerge><feMergeNode in="edge"/><feMergeNode in="floor"/><feMergeNode in="dark"/></feMerge></filter></defs>
<g transform="translate({265 - wide / 2} {H * .36}) scale({wide / 60})"><g transform="translate(-24 -24)" filter="url(#press)">{shapes}</g></g></svg>'''
d = tempfile.mkdtemp()
open(f"{d}/a.svg", "w").write(svg)
subprocess.run(["node", "-e", f'''
const {{ chromium }} = require("playwright");(async()=>{{const b=await chromium.launch();const p=await b.newPage({{viewport:{{width:{W},height:{H}}}}});
await p.setContent('<body style="margin:0;background:transparent">'+require("fs").readFileSync("{d}/a.svg","utf8"));await p.screenshot({{path:"{d}/a.png",omitBackground:true}});await b.close()}})()'''], check=True)
base.alpha_composite(Image.open(f"{d}/a.png").convert("RGBA"))
base.save(out, optimize=True)
print(out, base.size, os.path.getsize(out))

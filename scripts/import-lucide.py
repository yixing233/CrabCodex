"""Convert the selected lucide-static 1.88.0 SVGs into Android vector resources.

Input: .local/lucide/*.svg from the SHA-512 verified npm archive.
Only path, circle and rounded rect geometry is accepted; no raster assets.
"""
from pathlib import Path
import xml.etree.ElementTree as ET
from xml.sax.saxutils import quoteattr

ROOT = Path(__file__).resolve().parents[1]
NAMES = ['message-square', 'folder', 'history', 'settings-2', 'chevron-down',
         'square-pen', 'arrow-up', 'square', 'plus', 'refresh-cw', 'file-diff',
         'copy', 'check', 'terminal', 'list-checks', 'brain', 'wrench', 'search', 'panel-right', 'globe', 'x']

for name in NAMES:
    paths = []
    for shape in ET.parse(ROOT / '.local/lucide' / f'{name}.svg').getroot():
        tag = shape.tag.split('}')[-1]
        a = shape.attrib
        if tag == 'path':
            path = a['d']
        elif tag == 'circle':
            x, y, r = (float(a[k]) for k in ['cx', 'cy', 'r'])
            path = f'M{x-r},{y}a{r},{r} 0 1,0 {r*2},0a{r},{r} 0 1,0 {-r*2},0'
        elif tag == 'rect':
            x, y, w, h = (float(a[k]) for k in ['x', 'y', 'width', 'height'])
            r = float(a.get('rx', 0))
            path = f'M{x+r},{y}h{w-2*r}a{r},{r} 0 0,1 {r},{r}v{h-2*r}a{r},{r} 0 0,1 {-r},{r}h{-w+2*r}a{r},{r} 0 0,1 {-r},{-r}v{-h+2*r}a{r},{r} 0 0,1 {r},{-r}z'
        else:
            raise ValueError(f'Unexpected SVG element: {tag}')
        paths.append('    <path android:fillColor="@android:color/transparent" android:strokeColor="#FF000000" android:strokeWidth="2" android:strokeLineCap="round" android:strokeLineJoin="round" android:pathData=' + quoteattr(path) + ' />')
    output = '<!-- Lucide 1.88.0; see runtime/licenses/lucide-LICENSE.txt. -->\n<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="24dp" android:height="24dp" android:viewportWidth="24" android:viewportHeight="24">\n' + '\n'.join(paths) + '\n</vector>\n'
    (ROOT / 'app/src/main/res/drawable' / ('lucide_' + name.replace('-', '_') + '.xml')).write_text(output, encoding='utf-8')

"""Génère la police « Compteur 407 » à partir de Michroma (Google Fonts, licence OFL).

Michroma reprend le style Microgramma des chiffres du compteur de la Peugeot 407. Retouches :
- le « 1 » perd son pied (le compteur dessine un 1 avec drapeau, sans pied) et prend les marges des
  autres chiffres au lieu de la largeur fixe de Michroma ;
- le « ° », dessiné à mi-hauteur dans Michroma, est réduit et remonté en haut des chiffres.
Conformément à l'OFL, la police modifiée est renommée.

Usage :
    python tools/fonts/build_compteur407.py <Michroma.ttf> <sortie.ttf>
Michroma.ttf : https://fonts.google.com/specimen/Michroma (licence : docs/licenses/OFL-Michroma.txt)
"""
import sys

from fontTools.ttLib import TTFont

FAMILY = "Compteur 407"
POSTSCRIPT = "Compteur407-Regular"


def remove_one_foot(font):
    """Remplace le pied du « 1 » par le bas de la hampe (même chasse, même drapeau)."""
    glyf = font["glyf"]
    name = font.getBestCmap()[ord("1")]
    glyph = glyf[name]
    coords = list(glyph.getCoordinates(glyf)[0])

    # Contour d'origine (unités 2048) : pied de x=388 à 1730 sur y=0..160, hampe de x=1002 à 1194
    expected_foot = [(388, 0), (388, 160), (1002, 160)]
    if [tuple(map(int, p)) for p in coords[:3]] != expected_foot or glyph.numberOfContours != 1:
        raise SystemExit("Contour du « 1 » inattendu : version de Michroma différente, retouche à revoir")

    stem_left, stem_right = coords[2][0], coords[8][0]
    new_coords = [(stem_left, 0)] + coords[3:8] + [(stem_right, 0)]

    from fontTools.pens.ttGlyphPen import TTGlyphPen
    pen = TTGlyphPen(None)
    pen.moveTo(new_coords[0])
    for point in new_coords[1:]:
        pen.lineTo(point)
    pen.closePath()
    new_glyph = pen.glyph()
    # Le glyphe reconstruit par le stylo n'a pas d'instructions de hinting (l'ancien ne correspond
    # plus au contour)
    new_glyph.recalcBounds(glyf)
    glyf[name] = new_glyph


def tighten_one(font):
    """Donne au « 1 » les marges des autres chiffres (128 unités de chaque côté), comme sur le
    compteur, au lieu de la largeur fixe de Michroma qui l'entoure de grands blancs."""
    side_bearing = 128
    glyf = font["glyf"]
    name = font.getBestCmap()[ord("1")]
    glyph = glyf[name]
    glyph.recalcBounds(glyf)

    glyph.coordinates.translate((side_bearing - glyph.xMin, 0))
    glyph.recalcBounds(glyf)
    font["hmtx"][name] = (glyph.xMax + side_bearing, side_bearing)


def fix_degree(font):
    """Remonte le « ° » de Michroma (dessiné à mi-hauteur) et le réduit : haut aligné sur les chiffres."""
    from fontTools.pens.transformPen import TransformPen
    from fontTools.pens.ttGlyphPen import TTGlyphPen

    glyf = font["glyf"]
    name = font.getBestCmap()[ord("°")]
    glyph = glyf[name]
    glyph.recalcBounds(glyf)
    cap_height = font["OS/2"].sCapHeight

    scale = 0.62
    # Après réduction autour de l'origine, le haut doit tomber sur la hauteur des chiffres
    dy = cap_height - glyph.yMax * scale
    dx = glyph.xMin - glyph.xMin * scale  # garde l'approche gauche d'origine

    pen = TTGlyphPen(font.getGlyphSet())
    font.getGlyphSet()[name].draw(TransformPen(pen, (scale, 0, 0, scale, dx, dy)))
    new_glyph = pen.glyph()
    new_glyph.recalcBounds(glyf)
    glyf[name] = new_glyph

    advance, lsb = font["hmtx"][name]
    font["hmtx"][name] = (int(round(glyph.xMin + (glyph.xMax - glyph.xMin) * scale + glyph.xMin)), new_glyph.xMin)


def rename(font):
    names = font["name"]
    for record in list(names.names):
        if record.nameID in (1, 16):
            names.setName(FAMILY, record.nameID, record.platformID, record.platEncID, record.langID)
        elif record.nameID == 4:
            names.setName(FAMILY + " Regular", record.nameID, record.platformID, record.platEncID, record.langID)
        elif record.nameID == 6:
            names.setName(POSTSCRIPT, record.nameID, record.platformID, record.platEncID, record.langID)
        elif record.nameID == 3:
            names.setName(POSTSCRIPT + ";dérivée de Michroma", record.nameID, record.platformID, record.platEncID, record.langID)
    names.setName("Dérivée de Michroma (OFL) : « 1 » sans pied, pour CarLauncher", 10, 3, 1, 0x409)


def main(source, output):
    font = TTFont(source)
    remove_one_foot(font)
    tighten_one(font)
    fix_degree(font)
    rename(font)
    font.save(output)
    print("Police générée :", output)


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])

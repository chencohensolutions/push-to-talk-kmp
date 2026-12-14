"""The two inputs of litert_pipeline.py, made from the app's head cut-out. Self-contained: numpy + PIL (+ scipy for one
connected-components step). This is the same maths as the face tests (batch/head_prep.py, neck_gen.py, passport.py).

Inputs
  cut : PIL RGBA head cut-out (face, hair, ears, glasses; no neck, no body), any size. Alpha = the head mask.
  P   : face landmarks of the cut-out, N x 2 float array in cut-out pixels, MediaPipe Face Mesh / ML Kit Face Mesh
        indexing (468 or 478 points). Used: the whole set (its bounding box and convex hull), 33 and 263 (outer eye
        corners), 152 (chin), 172 and 397 (jaw corners).
Outputs
  canvas(cut, P)  -> 512x512 RGB passport canvas: the head on plain grey with a simple neck and t-shirt (img2img start image)
  ref(cut, P)     -> 512x512 RGB identity reference: the head on light grey, square crop, a skin-coloured neck patch under
                     the chin (the IP-Adapter image)
Landmarks are mapped through the same affine transforms as the pixels (the tests re-detected them on each image; the
difference is a pixel or so)."""
import numpy as np
from PIL import Image, ImageDraw, ImageFilter

S = 512
BG = (222, 223, 226)                 # canvas background: plain light grey
REF_BG = (215, 215, 218)             # identity reference background
SHIRT = (88, 100, 118)               # t-shirt colour
F, CY = 190, 250                     # canvas: face-landmark box height, and the box centre's y (x is 256)
HEAD_MAX = 330                       # head_in: the head's longer side, centred on white 512


def _affine(P, k, tx, ty):
    """landmarks through x' = k*x + tx, y' = k*y + ty"""
    return P * k + np.array([tx, ty])


def _hull_mask(P, size):
    """filled convex hull of the landmarks (the face area), L image"""
    from scipy.spatial import ConvexHull
    m = Image.new("L", size, 0); ImageDraw.Draw(m).polygon([tuple(q) for q in P[ConvexHull(P).vertices]], fill=255)
    return np.asarray(m) > 0


def _skin(a, P):
    """median face colour: pixels inside the landmark hull that aren't near-white"""
    inside = _hull_mask(P, (a.shape[1], a.shape[0]))
    return np.median(a[inside & (a.min(2) < 230)], 0)


def _bbox(alpha):
    """bounding box of the head mask, threshold 30/255 (as head_prep.py)"""
    ys, xs = np.nonzero(alpha > 30)
    return xs.min(), ys.min(), xs.max() + 1, ys.max() + 1


def neck_shape(P, kk, size):
    """a neck under the chin: a rectangle 0.6 x jaw width wide from the jaw corners down to kk x (eye-to-chin) below the
    chin, with a rounded end. Returns (L mask, end y)."""
    chin = P[152]; eye = (P[33] + P[263]) / 2; ec = chin[1] - eye[1]
    jl, jr = P[172][0], P[397][0]; w = jr - jl; cx = chin[0]; hw = 0.3 * w
    end = chin[1] + kk * ec; r = min(hw, 0.6 * kk * ec)
    m = Image.new("L", size, 0); d = ImageDraw.Draw(m)
    y0 = min(P[172][1], P[397][1])
    d.rectangle([cx - hw, y0, cx + hw, end - r], fill=255)
    d.ellipse([cx - hw, end - 2 * r, cx + hw, end], fill=255)
    return m, end


# ---------------- identity reference (head_prep.py + neck_gen.py) ----------------
def ref(cut, P, even_skin=False):
    rgb, al = cut.convert("RGB"), cut.getchannel("A")
    x0, y0, x1, y1 = _bbox(np.asarray(al))
    # head pixels on light grey, square crop around the head box (side = longer side x 1.04), scaled to 512
    cx, cy = (x0 + x1) / 2, (y0 + y1) / 2; s = max(x1 - x0, y1 - y0) * 1.04 / 2
    pad = int(s) + 2                                                           # the square may reach past the cut-out
    img = Image.new("RGB", (cut.width + 2 * pad, cut.height + 2 * pad), REF_BG); img.paste(rgb, (pad, pad), al)
    cx, cy = cx + pad, cy + pad; P = P + pad
    box = (int(cx - s), int(cy - s), int(cx + s), int(cy + s))
    k = S / (box[2] - box[0])
    out = img.crop(box).resize((S, S))
    R = _affine(P, k, -box[0] * k, -box[1] * k)
    if even_skin: out = _even_skin(out, R)
    # neck patch: under the chin the reference shows grey background (and a light cut-out rim), which the model reads as
    # a white collar, so paint a skin-coloured neck (0.82 x the face's median colour) there
    rn, _ = neck_shape(R, 0.6, (S, S)); ra = np.asarray(out, np.float32)
    sk = _skin(ra, R)
    bgm = ((np.abs(ra - [215, 215, 218]).max(2) < 12) | (ra.min(2) > 200)).astype(np.float32)   # background + light rim
    bgm = np.asarray(Image.fromarray((bgm * 255).astype(np.uint8)).filter(ImageFilter.MaxFilter(5)), np.float32) / 255
    bgm = bgm * (np.arange(S)[:, None] > R[152][1] - 0.03 * S)                                  # never touch the face
    nk = (np.asarray(rn.filter(ImageFilter.GaussianBlur(4)), np.float32) / 255 * bgm)[..., None]
    return Image.fromarray((ra * (1 - nk) + sk * 0.82 * nk).clip(0, 255).astype(np.uint8))


def _even_skin(img, P):
    """optional: removes low-frequency colour blotches (redness) from the face, keeps detail (the tests used it for one
    person with blotchy skin). Needs scikit-image (Lab colour); a Kotlin port can do the same in any Lab implementation."""
    from scipy.spatial import ConvexHull
    from scipy.ndimage import gaussian_filter
    from skimage import color
    H = P[ConvexHull(P).vertices]; c = P.mean(0); H = c + (H - c) * np.array([1.0, 1.12]); H[:, 1] -= 0.04 * np.ptp(P[:, 1])
    face = Image.new("L", img.size, 0); ImageDraw.Draw(face).polygon([tuple(q) for q in H], fill=255)
    lab = color.rgb2lab(np.asarray(img, np.float32) / 255)
    fm = np.asarray(face.filter(ImageFilter.GaussianBlur(6)), np.float32) / 255
    fm = fm * np.clip((gaussian_filter(lab[..., 0], 1.5) - 30) / 20, 0, 1)        # leave dark bits (eyes, brows, frames)
    sm = np.stack([gaussian_filter(lab[..., c], 10) for c in (1, 2)], -1)
    for i, c in enumerate((1, 2)):
        mean = np.median(lab[..., c][fm > 0.9]); lab[..., c] = lab[..., c] - fm * 0.8 * (sm[..., i] - mean)
    return Image.fromarray((color.lab2rgb(lab) * 255).clip(0, 255).astype(np.uint8))


# ---------------- passport canvas (head_prep.py head_in + neck_gen.masks + passport.canvas) ----------------
def head_in(cut, P):
    """the head scaled so its longer side is 330 px, centred on white 512 (RGB), plus its landmarks"""
    al = cut.getchannel("A"); x0, y0, x1, y1 = _bbox(np.asarray(al))
    head, hm = cut.convert("RGB").crop((x0, y0, x1, y1)), al.crop((x0, y0, x1, y1))
    sc = HEAD_MAX / max(head.size)
    head = head.resize((round(head.width * sc), round(head.height * sc)))
    hm = hm.resize((round(hm.width * sc), round(hm.height * sc)))
    c = Image.new("RGB", (S, S), "white"); x, y = (S - head.width) // 2, (S - head.height) // 2
    c.paste(head, (x, y), hm)
    return c, _affine(P, sc, x - x0 * sc, y - y0 * sc)


def silhouette(hi, P):
    """head mask of head_in: every non-white pixel, grown 7 px, nothing lower than 0.45 x jaw width below the chin, plus a
    tiny neck stub, largest blob only, blurred 4 (neck_gen.masks(hi, 0.05) without the segmenter's hair/face check below
    the jaw: the cut-out has nothing else there)"""
    from scipy.ndimage import label
    a = np.asarray(hi)
    sil = Image.fromarray(((a.min(2) < 240) * 255).astype(np.uint8)).filter(ImageFilter.MaxFilter(15))
    chin = P[152][1]; w = P[397][0] - P[172][0]
    ImageDraw.Draw(sil).rectangle([0, chin + 0.45 * w, S, S], fill=0)
    neck, _ = neck_shape(P, 0.05, (S, S))
    head = np.maximum(np.asarray(sil), np.asarray(neck))
    lab, nl = label(head > 127)
    if nl > 1: head = head * (lab == np.argmax(np.bincount(lab.ravel())[1:]) + 1)
    return Image.fromarray(head.astype(np.uint8)).filter(ImageFilter.GaussianBlur(4))


def canvas(cut, P):
    hi, Ph = head_in(cut, P)
    gm = silhouette(hi, Ph)
    # place the head: landmark box F px tall, its centre at (256, CY)
    (bx0, by0), (bx1, by1) = Ph.min(0), Ph.max(0)
    cx, cy, fh = (bx0 + bx1) / 2, (by0 + by1) / 2, by1 - by0; k = F / fh
    inv = (1 / k, 0, cx - (S / 2) / k, 0, 1 / k, cy - CY / k)                # output -> input pixel map
    hi = hi.transform((S, S), Image.AFFINE, inv, Image.BICUBIC, fillcolor="white")
    gm = gm.transform((S, S), Image.AFFINE, inv, Image.BILINEAR, fillcolor=0)
    P2 = _affine(Ph, k, S / 2 - cx * k, CY - cy * k)
    a = np.asarray(hi, np.float32)
    skin = tuple(int(v) for v in _skin(a, P2))
    neck = tuple(int(v * 0.85) for v in skin)
    chin = P2[152][1]; jw = P2[397][0] - P2[172][0]; c = S // 2
    hw = 0.3 * jw; sy = chin + 0.26 * F                                        # neck half-width, shoulder line
    g = Image.new("RGB", (S, S), BG); d = ImageDraw.Draw(g)
    d.rectangle([c - hw, chin - 0.25 * F, c + hw, sy + 0.2 * F], fill=neck)
    d.rounded_rectangle([c - 1.05 * F, sy, c + 1.05 * F, S + 200], radius=int(0.45 * F), fill=SHIRT)
    d.pieslice([c - hw * 1.25, sy - 0.18 * F, c + hw * 1.25, sy + 0.22 * F], 0, 180, fill=neck)   # crew-neck opening
    g = g.filter(ImageFilter.GaussianBlur(3))
    gm = gm.point(lambda v: 255 if v > 200 else 0).filter(ImageFilter.MinFilter(7)).filter(ImageFilter.GaussianBlur(1.5))
    g.paste(hi, (0, 0), gm)
    return g

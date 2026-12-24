#!/usr/bin/env python3
"""人工/发布前真实 OCR 资源包与断网 WASM 验收脚本（不进入常规 CI，依赖外部 CDN 与本机 Chromium）。"""
import argparse, hashlib, json, pathlib, urllib.request
from PIL import Image, ImageDraw, ImageFont
from playwright.sync_api import sync_playwright

FILES = {
    "tesseract.min.js": ("https://cdn.jsdelivr.net/npm/tesseract.js@5.1.1/dist/tesseract.min.js", 66695, "a8e29918d098b2b06e1012bdaeffb4aec0445c5d5654709023e0bd1f442a80e8"),
    "worker.min.js": ("https://cdn.jsdelivr.net/npm/tesseract.js@5.1.1/dist/worker.min.js", 123724, "aca1229639fc9907d86f96e825955a2b7c5716d17f3bc3acd71f9c7ab66181fc"),
    "tesseract-core-simd-lstm.wasm.js": ("https://cdn.jsdelivr.net/npm/tesseract.js-core@5.1.1/tesseract-core-simd-lstm.wasm.js", 3938657, "ce20eda9533cbed1e6c2b4276fbae1e0adc61b6754b5513084be601787b457cf"),
    "tessdata/chi_sim.traineddata.gz": ("https://tessdata.projectnaptha.com/4.0.0_fast/chi_sim.traineddata.gz", 1730011, "3aa140069a09796b8cb8d3ccd0c052e8ed67f20cddb24b70ffa3344b3b94346b"),
}

def fetch(root: pathlib.Path):
    for rel, (url, size, sha) in FILES.items():
        dst = root / rel
        dst.parent.mkdir(parents=True, exist_ok=True)
        if not dst.exists() or dst.stat().st_size != size:
            urllib.request.urlretrieve(url, dst)
        data = dst.read_bytes()
        assert len(data) == size, f"{rel} size {len(data)} != {size}"
        assert hashlib.sha256(data).hexdigest() == sha, f"{rel} sha256 mismatch"

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--cache-dir", default="/tmp/rm4-ocr-real-pack")
    ap.add_argument("--chromium", default="/usr/local/bin/chromium")
    ap.add_argument("--output", default="")
    args = ap.parse_args()
    root = pathlib.Path(args.cache_dir); root.mkdir(parents=True, exist_ok=True)
    fetch(root)
    font_path = "/usr/share/fonts/opentype/noto/NotoSansCJK-Regular.ttc"
    img = Image.new("RGB", (900, 240), "white")
    ImageDraw.Draw(img).text((40, 70), "离线识别测试 2026", font=ImageFont.truetype(font_path, 64), fill="black")
    img.save(root / "input.png")
    urls = {f"https://rm4ocr.test/{rel}": root / rel for rel in FILES}
    urls["https://rm4ocr.test/input.png"] = root / "input.png"
    html = """<!doctype html><html><head><script src="https://rm4ocr.test/tesseract.min.js"></script></head><body><script>
window.runReal = async () => {
  const worker = await Tesseract.createWorker('chi_sim', 1, {
    workerPath: 'https://rm4ocr.test/worker.min.js',
    corePath: 'https://rm4ocr.test/tesseract-core-simd-lstm.wasm.js',
    langPath: 'https://rm4ocr.test/tessdata',
    gzip: true,
    cacheMethod: 'none',
    workerBlobURL: false
  });
  const res = await worker.recognize('https://rm4ocr.test/input.png', {}, { blocks: true, text: true });
  await worker.terminate();
  return { text: res.data.text.trim(), confidence: res.data.confidence,
    lines: (res.data.lines || []).map(l => ({ text: l.text.trim(), confidence: l.confidence, bbox: l.bbox })) };
};
</script></body></html>"""
    with sync_playwright() as p:
        browser = p.chromium.launch(headless=True, executable_path=args.chromium, args=["--no-sandbox"])
        ctx = browser.new_context()
        def handler(route):
            url = route.request.url
            if url == "https://rm4ocr.test/":
                route.fulfill(status=200, content_type="text/html", body=html); return
            f = urls.get(url)
            if not f or not f.exists():
                route.fulfill(status=404, body="not found"); return
            ct = "application/javascript" if url.endswith(".js") else ("image/png" if url.endswith(".png") else "application/octet-stream")
            route.fulfill(status=200, content_type=ct, body=f.read_bytes())
        ctx.route("https://rm4ocr.test/**", handler)
        ctx.set_offline(True)
        page = ctx.new_page()
        page.goto("https://rm4ocr.test/")
        res = page.evaluate("window.runReal()")
        browser.close()
    assert "离线识别测试 2026" in res["text"], res
    out = json.dumps(res, ensure_ascii=False, indent=2)
    print(out)
    if args.output:
        pathlib.Path(args.output).write_text(out + "\n")

if __name__ == "__main__":
    main()

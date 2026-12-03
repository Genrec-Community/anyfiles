"""Creates one small sample of each supported format for the emulator smoke test."""
import sys, pathlib
out = pathlib.Path(sys.argv[1]); out.mkdir(parents=True, exist_ok=True)

from docx import Document
d = Document(); d.add_heading("AnyFiles sample", 0); d.add_paragraph("Hello from WordCraft inside AnyFiles."); d.save(out / "sample.docx")

from openpyxl import Workbook
wb = Workbook(); ws = wb.active; ws.append(["Item", "Qty", "Price"]); ws.append(["Apple", 3, 1.5]); ws.append(["Pear", 2, 2.25]); ws["D2"] = "=B2*C2"; wb.save(out / "sample.xlsx")

from pptx import Presentation
p = Presentation(); s = p.slides.add_slide(p.slide_layouts[0]); s.shapes.title.text = "AnyFiles sample"; s.placeholders[1].text = "Hello from DeckCraft"; p.save(out / "sample.pptx")

from reportlab.pdfgen import canvas
c = canvas.Canvas(str(out / "sample.pdf")); c.drawString(100, 750, "Hello from PdfCraft inside AnyFiles."); c.showPage(); c.save()

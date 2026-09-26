from html import unescape
from pathlib import Path
from xml.etree import ElementTree
from zipfile import ZipFile

from docx import Document
from pypdf import PdfReader


class DocumentParseError(Exception):
    pass


def resolve_safe_file(file_path: str, upload_root: Path) -> Path:
    target = Path(file_path).resolve()
    root = upload_root.resolve()
    if target != root and root not in target.parents:
        raise DocumentParseError("文件路径不在允许的上传目录下")
    if not target.exists() or not target.is_file():
        raise DocumentParseError("文件不存在")
    return target


def extract_text(file_path: str, upload_root: Path) -> str:
    target = resolve_safe_file(file_path, upload_root)
    suffix = target.suffix.lower()
    if suffix == ".pdf":
        return _extract_pdf(target)
    if suffix == ".docx":
        return _extract_docx(target)
    if suffix == ".doc":
        raise DocumentParseError("暂不支持解析旧版 DOC，请上传 PDF 或 DOCX")
    raise DocumentParseError("文件格式不支持")


def _extract_pdf(path: Path) -> str:
    reader = PdfReader(str(path))
    return "\n".join(page.extract_text() or "" for page in reader.pages).strip()


def _extract_docx(path: Path) -> str:
    document = Document(str(path))
    parts = []
    parts.extend(paragraph.text for paragraph in document.paragraphs)
    for table in document.tables:
        for row in table.rows:
            for cell in row.cells:
                parts.extend(paragraph.text for paragraph in cell.paragraphs)
    for section in document.sections:
        parts.extend(paragraph.text for paragraph in section.header.paragraphs)
        parts.extend(paragraph.text for paragraph in section.footer.paragraphs)

    text = _clean_text_parts(parts)
    if text:
        return text
    return _extract_docx_xml_text(path)


def _extract_docx_xml_text(path: Path) -> str:
    parts = []
    with ZipFile(path) as docx:
        for name in docx.namelist():
            if not name.startswith("word/") or not name.endswith(".xml"):
                continue
            root = ElementTree.fromstring(docx.read(name))
            for node in root.iter("{http://schemas.openxmlformats.org/wordprocessingml/2006/main}t"):
                if node.text:
                    parts.append(node.text)
    return _clean_text_parts(parts)


def _clean_text_parts(parts) -> str:
    cleaned = []
    seen = set()
    for part in parts:
        text = unescape(str(part)).strip()
        if not text or text in seen:
            continue
        seen.add(text)
        cleaned.append(text)
    return "\n".join(cleaned)

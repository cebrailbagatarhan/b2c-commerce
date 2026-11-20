export const importColumns = ["skuCode", "barcode", "publicPrice", "stockQuantity", "vatRate", "name", "slug", "categorySlug", "brandName", "description", "saleUnit", "packageQuantity"] as const;
/** Files made from the earlier template (without the unit columns) stay valid: blank = keep existing / ADET,1. */
const legacyColumnCount = 10;
export type ImportRow = Record<typeof importColumns[number], string>;
export type ImportLine = { row: number; action: "CREATE" | "UPDATE"; input: ImportRow; before: Record<string,string>; after: Record<string,string>; errors: string[] };
export type ImportPreview = { id: string; lines: ImportLine[]; valid: boolean; status: "PREVIEW" | "APPLIED" };

function csvRows(text: string): string[][] {
  const delimiter = text.split(/\r?\n/, 1)[0].includes(";") ? ";" : ",";
  const rows: string[][] = []; let row: string[] = [], cell = "", quoted = false;
  for (let i=0; i<text.length; i++) {
    const c=text[i];
    if(c==='"') { if(quoted && text[i+1]==='"') { cell+='"'; i++; } else if(quoted || cell.length===0) quoted=!quoted; else throw new Error("CSV tırnakları hatalı."); }
    else if(c===delimiter && !quoted) { row.push(cell); cell=""; }
    else if((c==='\n'||c==='\r') && !quoted) { if(c==='\r'&&text[i+1]==='\n')i++; row.push(cell); rows.push(row);row=[];cell=""; }
    else cell+=c;
    if(rows.length>1001)throw new Error("En fazla 1000 veri satırı yükleyin.");
  }
  if(quoted)throw new Error("CSV içinde kapatılmamış tırnak var.");
  if(cell.length||row.length){row.push(cell);rows.push(row);}
  return rows;
}
export async function readImportFile(file: File): Promise<ImportRow[]> {
  if(file.size>2*1024*1024)throw new Error("Dosya en fazla 2 MB olmalı.");
  let matrix: string[][];
  if(/\.csv$/i.test(file.name)) matrix=csvRows((await file.text()).replace(/^\uFEFF/,""));
  else if(/\.xlsx$/i.test(file.name)) {
    const { Workbook }=await import("exceljs"); const workbook=new Workbook();
    await workbook.xlsx.load(await file.arrayBuffer());
    if(workbook.worksheets.length!==1)throw new Error("Dosya yalnız bir çalışma sayfası içermeli.");
    const sheet=workbook.worksheets[0];
    if(sheet.rowCount>1001||sheet.columnCount>importColumns.length)throw new Error("Şablon sütunlarını ve en fazla 1000 veri satırını kullanın.");
    matrix=[];
    sheet.eachRow({includeEmpty:true},(row,rowNumber)=>{
      const values=importColumns.map((_,index)=>{
        const value=row.getCell(index+1).value;
        if(value===null||value===undefined)return "";
        if(typeof value==="object")throw new Error(`Satır ${rowNumber}: formül, bağlantı veya zengin metin yerine düz değer kullanın.`);
        if(rowNumber>1&&index<2&&typeof value!=="string")throw new Error(`Satır ${rowNumber}: SKU ve barkod hücrelerini metin olarak girin; baştaki sıfırlar korunmalı.`);
        return String(value);
      }); matrix.push(values);
    });
  } else throw new Error("CSV veya XLSX dosyası seçin.");
  const header=matrix.shift()?.map(s=>s.trim());
  const legacyHeader=!!header&&header.length>=legacyColumnCount&&header.slice(legacyColumnCount).every(s=>s==="")
    &&header.slice(0,legacyColumnCount).every((s,i)=>s===importColumns[i]);
  if(!header||!(legacyHeader||(header.length===importColumns.length&&header.every((s,i)=>s===importColumns[i]))))throw new Error("Sütun adları ve sırası şablonla aynı olmalı.");
  const width=header.length;
  const rows=matrix.filter(row=>row.some(s=>s.trim()!==""));
  if(rows.length===0||rows.length>1000)throw new Error("Dosya 1–1000 veri satırı içermeli.");
  return rows.map((row,index)=>{
    if(row.length!==width)throw new Error(`Satır ${index+2}: sütun sayısı hatalı.`);
    return Object.fromEntries(importColumns.map((key,i)=>[key,row[i]??""])) as ImportRow;
  });
}
export async function downloadImportTemplate() {
  const { Workbook }=await import("exceljs"); const workbook=new Workbook();const sheet=workbook.addWorksheet("Urunler");
  sheet.addRow([...importColumns]);sheet.getRow(1).font={bold:true};
  importColumns.forEach((_,i)=>{sheet.getColumn(i+1).width=24;sheet.getColumn(i+1).numFmt="@";});
  const buffer=await workbook.xlsx.writeBuffer();
  const url=URL.createObjectURL(new Blob([buffer as BlobPart],{type:"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"}));
  const a=document.createElement("a");a.href=url;a.download="urun-aktarim-sablonu.xlsx";a.click();window.setTimeout(()=>URL.revokeObjectURL(url),1000);
}

export const IMPORT_PREVIEW_PAGE_SIZE = 50;
export type ImportPreviewFilterMode = "all" | "errors" | "create" | "update";
export type ImportPreviewSummary = {
  total: number;
  createCount: number;
  updateCount: number;
  errorCount: number;
};

function normalizeSearchText(value: string): string {
  return value.normalize("NFD").replace(/[\u0300-\u036f]/g, "").toLocaleLowerCase("tr-TR").replace(/ı/g, "i");
}

export function summarizeImportLines(lines: readonly ImportLine[]): ImportPreviewSummary {
  let createCount = 0;
  let updateCount = 0;
  let errorCount = 0;
  for (const line of lines) {
    if (line.action === "CREATE") createCount++;
    else if (line.action === "UPDATE") updateCount++;
    if (line.errors.length > 0) errorCount++;
  }
  return { total: lines.length, createCount, updateCount, errorCount };
}

export function filterImportLines(
  lines: readonly ImportLine[],
  mode: ImportPreviewFilterMode,
  query = "",
): ImportLine[] {
  const term = normalizeSearchText(query.trim());
  return lines.filter((line) => {
    if (mode === "errors" && line.errors.length === 0) return false;
    if (mode === "create" && line.action !== "CREATE") return false;
    if (mode === "update" && line.action !== "UPDATE") return false;
    if (!term) return true;
    const haystack = normalizeSearchText([
      String(line.row),
      line.input?.skuCode ?? "",
      line.input?.barcode ?? "",
      line.input?.name ?? "",
      line.input?.slug ?? "",
      line.input?.brandName ?? "",
      line.input?.categorySlug ?? "",
      ...line.errors,
    ].join(" "));
    return haystack.includes(term);
  });
}

export function paginateImportLines(
  lines: readonly ImportLine[],
  page: number,
  pageSize = IMPORT_PREVIEW_PAGE_SIZE,
): { items: ImportLine[]; page: number; totalPages: number; totalItems: number } {
  const safeSize = Math.max(1, pageSize);
  const totalItems = lines.length;
  const totalPages = Math.max(1, Math.ceil(totalItems / safeSize));
  const clampedPage = Math.min(Math.max(0, page), totalPages - 1);
  const start = clampedPage * safeSize;
  return {
    items: lines.slice(start, start + safeSize),
    page: clampedPage,
    totalPages,
    totalItems,
  };
}


package com.gzhu.admission.service.importer;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

/**
 * 生成 6 个 Excel 导入模板到仓库 docs/templates/（P0-6）。
 *
 * <p>运行方式：在 backend 目录执行
 * mvn exec:java -Dexec.mainClass=com.gzhu.admission.service.importer.TemplateGenerator</p>
 */
public final class TemplateGenerator {

    private static final String TEMPLATE_DIR = "docs/templates";
    private static final int COLUMN_WIDTH = 18 * 256;

    private TemplateGenerator() {
    }

    public static void main(String[] args) throws IOException {
        Path dir = resolveDir(args);
        Files.createDirectories(dir);

        write(dir.resolve("高中.xlsx"),
                new SheetSpec("data", ExcelImportService.HEADERS.get("schools-high"),
                        List.of("GZ001", "广州市第一中学", "1", "3", "2026")));
        write(dir.resolve("初中.xlsx"),
                new SheetSpec("data", ExcelImportService.HEADERS.get("schools-junior"),
                        List.of("CZ001", "广州市第二中学初中部", "2026")));
        write(dir.resolve("考生.xlsx"),
                new SheetSpec("data", ExcelImportService.HEADERS.get("students"),
                        List.of("S20260001", "张三", "CZ001", "685.5", "1")));
        write(dir.resolve("招生计划.xlsx"),
                new SheetSpec("data", ExcelImportService.HEADERS.get("plans"),
                        List.of("GZ001", "2", "1", "50", "620.0")),
                new SheetSpec("quota", List.of("junior_id", "allocated_quota"),
                        List.of("CZ001", "5")));
        write(dir.resolve("自主招生资格.xlsx"),
                new SheetSpec("data", ExcelImportService.HEADERS.get("qualifications"),
                        List.of("S20260001", "GZ001", "1", "3")));
        write(dir.resolve("志愿.xlsx"),
                new SheetSpec("data", ExcelImportService.HEADERS.get("choices"),
                        List.of("S20260001", "2", "1", "GZ001")));

        System.out.println("模板生成完成：共生成 6 个文件，目录 " + dir.toAbsolutePath());
    }

    /** 默认定位仓库 docs/templates（兼容从项目根或 backend 目录运行）。 */
    private static Path resolveDir(String[] args) {
        if (args.length > 0 && !args[0].isBlank()) {
            return Paths.get(args[0]);
        }
        Path cwd = Paths.get("").toAbsolutePath();
        if (Files.isDirectory(cwd.resolve("docs"))) {
            return cwd.resolve(TEMPLATE_DIR);
        }
        Path parent = cwd.getParent();
        if (parent != null && Files.isDirectory(parent.resolve("docs"))) {
            return parent.resolve(TEMPLATE_DIR);
        }
        return cwd.resolve(TEMPLATE_DIR);
    }

    private static void write(Path file, SheetSpec... sheets) throws IOException {
        try (Workbook workbook = new XSSFWorkbook()) {
            CellStyle headerStyle = headerStyle(workbook);
            for (SheetSpec spec : sheets) {
                Sheet sheet = workbook.createSheet(spec.name());
                Row header = sheet.createRow(0);
                for (int i = 0; i < spec.header().size(); i++) {
                    Cell cell = header.createCell(i);
                    cell.setCellValue(spec.header().get(i));
                    cell.setCellStyle(headerStyle);
                    sheet.setColumnWidth(i, COLUMN_WIDTH);
                }
                Row sample = sheet.createRow(1);
                for (int i = 0; i < spec.sample().size(); i++) {
                    sample.createCell(i).setCellValue(spec.sample().get(i));
                }
            }
            try (OutputStream out = Files.newOutputStream(file)) {
                workbook.write(out);
            }
        }
    }

    private static CellStyle headerStyle(Workbook workbook) {
        Font bold = workbook.createFont();
        bold.setBold(true);
        CellStyle style = workbook.createCellStyle();
        style.setFont(bold);
        return style;
    }

    private record SheetSpec(String name, List<String> header, List<String> sample) {
    }
}

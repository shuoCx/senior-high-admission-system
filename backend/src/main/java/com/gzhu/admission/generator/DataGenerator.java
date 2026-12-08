package com.gzhu.admission.generator;

import org.yaml.snakeyaml.Yaml;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * 可复现数据生成器（P0-3）。
 *
 * <p>用法（在仓库根目录执行）：</p>
 * <pre>
 *   mvn -f backend/pom.xml compile exec:java \
 *       -Dexec.mainClass=com.gzhu.admission.generator.DataGenerator \
 *       -Dexec.args="--profile small"
 * </pre>
 *
 * <p>支持参数：--profile small|large（默认 small）、--config &lt;yml 路径&gt;、
 * --out &lt;输出 SQL 路径&gt;、--seed &lt;种子&gt;。</p>
 *
 * <p>确定性约定（R-I07）：{@link Random}(seed) + 固定遍历顺序 + UTF-8 + 不写时间戳，
 * 同一 seed 两次输出逐字节一致。输出按外键顺序先 DELETE 后 INSERT：
 * junior_school → high_school → student → admission_plan →
 * quota_allocation → admission_qualification → application。</p>
 */
public final class DataGenerator {

    private static final int INSERT_CHUNK = 500;
    private static final int MAX_SCORE = 750;

    private static final String[] DISTRICTS = {
            "越秀", "荔湾", "海珠", "天河", "白云", "黄埔",
            "番禺", "花都", "南沙", "从化", "增城"
    };
    private static final String[] SURNAMES = {
            "陈", "李", "黄", "张", "刘", "梁", "王", "吴", "罗", "何",
            "谢", "周", "叶", "林", "邓", "冯", "曾", "钟", "谭", "蔡",
            "潘", "卢", "姚", "苏", "廖", "邹", "方", "许", "余", "杜",
            "孔", "魏", "程", "凌", "温", "古", "石", "龙", "贺", "莫"
    };
    private static final String GIVEN = "伟芳娜秀英敏静丽强磊洋艳勇军杰娟涛明超霞平刚华文辉浩宇轩然子涵雨欣思远嘉怡俊梓萱佑志";

    private final GeneratorConfig cfg;
    private final Random rng;

    private long applicationCount;

    private DataGenerator(GeneratorConfig cfg) {
        this.cfg = cfg;
        this.rng = new Random(cfg.getSeed());
    }

    public static void main(String[] args) throws Exception {
        Map<String, String> opts = parseArgs(args);
        String profile = opts.getOrDefault("profile", "small").trim();
        if (!"small".equals(profile) && !"large".equals(profile)) {
            System.err.println("未知 profile：" + profile + "（可选 small | large）");
            System.exit(2);
        }

        Path root = findProjectRoot();
        GeneratorConfig cfg = loadConfig(profile, opts.get("config"), root);
        if (opts.containsKey("seed")) {
            cfg.setSeed(Long.parseLong(opts.get("seed").trim()));
        }
        validate(cfg);

        String out = opts.containsKey("out") ? opts.get("out") : cfg.getOutputFile();
        Path outPath = root.resolve(out).toAbsolutePath().normalize();
        if (outPath.getParent() != null) {
            Files.createDirectories(outPath.getParent());
        }

        DataGenerator generator = new DataGenerator(cfg);
        generator.generate(profile, outPath);

        System.out.println("数据生成完成");
        System.out.println("  profile   = " + profile);
        System.out.println("  seed      = " + cfg.getSeed());
        System.out.println("  考生数    = " + cfg.getStudentCount());
        System.out.println("  志愿行数  = " + generator.applicationCount);
        System.out.println("  输出文件  = " + outPath);
    }

    // ------------------------------------------------------------------
    // 生成主流程（按外键顺序流式写出，避免把百万级志愿全部驻留内存）
    // ------------------------------------------------------------------

    private void generate(String profile, Path outPath) throws IOException {
        try (SqlWriter sql = new SqlWriter(outPath)) {
            sql.raw(header(profile));

            List<JuniorRow> juniors = generateJuniors(sql);
            List<HighRow> highs = generateHighs(sql);
            List<StudentRow> students = generateStudents(sql, juniors);
            List<PlanRow> plans = generatePlans(sql, highs);
            generateQuotaAllocations(sql, plans, juniors);
            generateQualifications(sql, highs, students);
            generateApplications(sql, students, highs);
        }
    }

    private String header(String profile) {
        StringBuilder sb = new StringBuilder();
        sb.append("-- =============================================================\n");
        sb.append("-- 模拟数据（由 DataGenerator 生成，请勿手工编辑）\n");
        sb.append("-- profile = ").append(profile)
                .append("，seed = ").append(cfg.getSeed()).append('\n');
        sb.append("-- 参数：year=").append(cfg.getYear())
                .append("，L=").append(cfg.getL())
                .append("，G1=").append(cfg.getG1())
                .append("，Delta=").append(cfg.getDelta()).append('\n');
        sb.append("-- 执行：mysql --default-character-set=utf8mb4 -uroot -p -e \"source sql/03-sample-data.sql\"\n");
        sb.append("-- =============================================================\n\n");
        sb.append("SET NAMES utf8mb4;\n");
        sb.append("USE admission_db;\n\n");
        sb.append("-- 按外键顺序清空静态数据（本脚本可重复执行）\n");
        sb.append("DELETE FROM `application`;\n");
        sb.append("DELETE FROM `admission_qualification`;\n");
        sb.append("DELETE FROM `quota_allocation`;\n");
        sb.append("DELETE FROM `admission_plan`;\n");
        sb.append("DELETE FROM `student`;\n");
        sb.append("DELETE FROM `junior_school`;\n");
        sb.append("DELETE FROM `high_school`;\n\n");
        return sb.toString();
    }

    private List<JuniorRow> generateJuniors(SqlWriter sql) throws IOException {
        sql.insertInto("junior_school", "`school_id`, `name`, `year`");
        List<JuniorRow> juniors = new ArrayList<>(cfg.getJuniorCount());
        for (int i = 0; i < cfg.getJuniorCount(); i++) {
            String id = String.format(Locale.ROOT, "J%03d", i + 1);
            String name = schoolName(i, "初级中学");
            juniors.add(new JuniorRow(id, name));
            sql.row(q(id) + ", " + q(name) + ", " + num(cfg.getYear()));
        }
        return juniors;
    }

    private List<HighRow> generateHighs(SqlWriter sql) throws IOException {
        sql.insertInto("high_school", "`school_id`, `name`, `grade_type`, `recruit_batch`, `year`");
        // 约 2/3 为示范性高中（第三批接收统招），其余为非示范性（第四批，R-A06/R-C03）
        int thirdBatch = cfg.getHighCount() * 2 / 3;
        List<HighRow> highs = new ArrayList<>(cfg.getHighCount());
        for (int i = 0; i < cfg.getHighCount(); i++) {
            String id = String.format(Locale.ROOT, "H%03d", i + 1);
            String name = schoolName(i, "中学");
            boolean third = i < thirdBatch;
            int gradeType = third ? 1 : 2;
            int recruitBatch = third ? 3 : 4;
            highs.add(new HighRow(id, name, gradeType, recruitBatch));
            sql.row(q(id) + ", " + q(name) + ", " + gradeType + ", " + recruitBatch + ", " + cfg.getYear());
        }
        return highs;
    }

    private List<StudentRow> generateStudents(SqlWriter sql, List<JuniorRow> juniors) throws IOException {
        int n = cfg.getStudentCount();
        List<RawStudent> raw = new ArrayList<>(n);

        // 小数据覆盖边界：总分恰为 G1 / G1-1 / L / L-1 及同分多人（R-B05/R-B06/R-E06）
        if (n <= 32) {
            int[] boundaries = {cfg.getG1(), cfg.getG1(), cfg.getG1(), cfg.getG1() - 1,
                    cfg.getL(), cfg.getL(), cfg.getL() - 1, cfg.getL() - 1};
            for (int score : boundaries) {
                if (raw.size() >= n) {
                    break;
                }
                raw.add(new RawStudent(nextName(), clampScore(score)));
            }
        }
        while (raw.size() < n) {
            raw.add(new RawStudent(nextName(), randomScore()));
        }

        // 总分降序（稳定排序：同分保持生成顺序），再按分数段分配同分序号
        raw.sort(Comparator.comparingInt(RawStudent::score).reversed());

        sql.insertInto("student", "`student_id`, `name`, `junior_id`, `total_score`, `tie_rank`");
        List<StudentRow> students = new ArrayList<>(n);
        int prevScore = Integer.MIN_VALUE;
        int tieRank = 0;
        for (int i = 0; i < n; i++) {
            RawStudent rs = raw.get(i);
            if (rs.score() != prevScore) {
                prevScore = rs.score();
                tieRank = 1;
            } else {
                tieRank++;
            }
            long studentId = i + 1L;
            String juniorId = juniors.get(i % juniors.size()).id();
            students.add(new StudentRow(studentId, rs.name(), juniorId, rs.score(), tieRank));
            sql.row(num(studentId) + ", " + q(rs.name()) + ", " + q(juniorId)
                    + ", " + num(rs.score()) + ", " + num(tieRank));
        }
        return students;
    }

    private List<PlanRow> generatePlans(SqlWriter sql, List<HighRow> highs) throws IOException {
        // R-C01：400 → 自招 10%（40）→ 名额分配 50%（200）→ 统招余 160
        int selfQuota = cfg.getPlanTotal() * 10 / 100;
        int quotaQuota = cfg.getPlanTotal() * 50 / 100;
        int remainderQuota = cfg.getPlanTotal() - selfQuota - quotaQuota;
        int firstLine = Math.max(cfg.getL(), cfg.getG1());
        int secondLine = Math.max(cfg.getL(), cfg.getG1() - cfg.getDelta());

        sql.insertInto("admission_plan",
                "`plan_id`, `year`, `high_school_id`, `batch`, `category`, `initial_quota`, `control_line`");
        List<PlanRow> plans = new ArrayList<>();
        long planId = 0;
        for (HighRow h : highs) {
            if (h.recruitBatch() == 3) {
                plans.add(appendPlan(sql, ++planId, h.id(), 1, 1, selfQuota, firstLine));
                plans.add(appendPlan(sql, ++planId, h.id(), 2, 2, quotaQuota, secondLine));
                plans.add(appendPlan(sql, ++planId, h.id(), 3, 3, remainderQuota, null));
            } else {
                plans.add(appendPlan(sql, ++planId, h.id(), 4, 3, cfg.getPlanTotal(), null));
            }
        }
        return plans;
    }

    private PlanRow appendPlan(SqlWriter sql, long planId, String highSchoolId, int batch,
                               int category, int quota, Integer controlLine) throws IOException {
        sql.row(num(planId) + ", " + num(cfg.getYear()) + ", " + q(highSchoolId) + ", " + batch
                + ", " + category + ", " + num(quota) + ", "
                + (controlLine == null ? "NULL" : num(controlLine)));
        return new PlanRow(planId, highSchoolId, batch, category, quota, controlLine);
    }

    private void generateQuotaAllocations(SqlWriter sql, List<PlanRow> plans, List<JuniorRow> juniors)
            throws IOException {
        sql.insertInto("quota_allocation", "`id`, `plan_id`, `junior_id`, `allocated_quota`");
        long id = 0;
        int juniorSize = juniors.size();
        for (PlanRow plan : plans) {
            if (plan.batch() != 2) {
                continue;
            }
            // 整除余数依次补给前几所初中，保证 sum(allocated_quota) == initial_quota
            int base = plan.quota() / juniorSize;
            int remainder = plan.quota() % juniorSize;
            for (int j = 0; j < juniorSize; j++) {
                int allocated = base + (j < remainder ? 1 : 0);
                id++;
                sql.row(num(id) + ", " + num(plan.id()) + ", " + q(juniors.get(j).id())
                        + ", " + num(allocated));
            }
        }
    }

    private void generateQualifications(SqlWriter sql, List<HighRow> highs, List<StudentRow> students)
            throws IOException {
        sql.insertInto("admission_qualification",
                "`id`, `student_id`, `high_school_id`, `qualified`, `exam_rank`");
        int perSchool = cfg.getStudentCount() >= 10000 ? 60 : 10;
        int take = Math.min(perSchool, students.size());
        long id = 0;
        int schoolIndex = 0;
        for (HighRow h : highs) {
            if (h.recruitBatch() != 3) {
                continue;
            }
            for (int k = 0; k < take; k++) {
                StudentRow st = students.get((int) (((long) schoolIndex * take + k) % students.size()));
                id++;
                // exam_rank 校内 1..take 唯一（R-F03），(student, school) 亦唯一
                sql.row(num(id) + ", " + num(st.id()) + ", " + q(h.id()) + ", 1, " + num(k + 1));
            }
            schoolIndex++;
        }
    }

    private void generateApplications(SqlWriter sql, List<StudentRow> students, List<HighRow> highs)
            throws IOException {
        List<HighRow> thirdBatch = new ArrayList<>();
        List<HighRow> fourthBatch = new ArrayList<>();
        for (HighRow h : highs) {
            if (h.recruitBatch() == 3) {
                thirdBatch.add(h);
            } else {
                fourthBatch.add(h);
            }
        }

        sql.insertInto("application",
                "`id`, `year`, `student_id`, `batch`, `choice_order`, `target_school_id`");
        long appId = 0;
        for (StudentRow st : students) {
            // 志愿上限 1/3/6/6（R-D01）；批次1/2/3 只能报第三批高中，批次4 只能报第四批高中
            appId = writeBatchChoices(sql, appId, st, 1, 1, thirdBatch, 30);
            appId = writeBatchChoices(sql, appId, st, 2, 3, thirdBatch, 70);
            appId = writeBatchChoices(sql, appId, st, 3, 6, thirdBatch, 100);
            appId = writeBatchChoices(sql, appId, st, 4, 6, fourthBatch, 100);
        }
        applicationCount = appId;
    }

    private long writeBatchChoices(SqlWriter sql, long appId, StudentRow st, int batch, int cap,
                                   List<HighRow> pool, int applyPercent) throws IOException {
        if (pool.isEmpty() || rng.nextInt(100) >= applyPercent) {
            return appId;
        }
        int maxChoices = Math.min(cap, pool.size());
        int count = 1 + rng.nextInt(maxChoices);

        // 同批次不得重复报同一高中（R-D03/R-I03）：从下标集合中无放回抽取
        Set<Integer> picked = new LinkedHashSet<>();
        while (picked.size() < count) {
            picked.add(rng.nextInt(pool.size()));
        }
        int order = 0;
        for (Integer index : picked) {
            order++;
            appId++;
            sql.row(num(appId) + ", " + num(cfg.getYear()) + ", " + num(st.id()) + ", " + batch
                    + ", " + order + ", " + q(pool.get(index).id()));
        }
        return appId;
    }

    // ------------------------------------------------------------------
    // 命名与分数
    // ------------------------------------------------------------------

    private static String schoolName(int index, String suffix) {
        String district = DISTRICTS[index % DISTRICTS.length];
        int sequence = index / DISTRICTS.length + 1;
        return "广州市" + district + "区第" + sequence + suffix;
    }

    private String nextName() {
        String surname = SURNAMES[rng.nextInt(SURNAMES.length)];
        char first = GIVEN.charAt(rng.nextInt(GIVEN.length()));
        char second = GIVEN.charAt(rng.nextInt(GIVEN.length()));
        return surname + first + second;
    }

    private int randomScore() {
        int score = (int) Math.round(cfg.getScoreMean() + cfg.getScoreStd() * rng.nextGaussian());
        return clampScore(score);
    }

    private static int clampScore(int score) {
        if (score < 0) {
            return 0;
        }
        return Math.min(score, MAX_SCORE);
    }

    // ------------------------------------------------------------------
    // 参数与配置
    // ------------------------------------------------------------------

    private static Map<String, String> parseArgs(String[] args) {
        Map<String, String> options = new LinkedHashMap<>();
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if (!arg.startsWith("--")) {
                continue;
            }
            String body = arg.substring(2);
            int eq = body.indexOf('=');
            if (eq >= 0) {
                options.put(body.substring(0, eq), body.substring(eq + 1));
            } else if (i + 1 < args.length && !args[i + 1].startsWith("--")) {
                options.put(body, args[++i]);
            } else {
                options.put(body, "true");
            }
        }
        return options;
    }

    private static Path findProjectRoot() {
        Path start = Path.of("").toAbsolutePath().normalize();
        for (Path dir = start; dir != null; dir = dir.getParent()) {
            if (Files.exists(dir.resolve("sql").resolve("01-schema.sql"))) {
                return dir;
            }
        }
        for (Path dir = start; dir != null; dir = dir.getParent()) {
            if (Files.exists(dir.resolve("backend").resolve("pom.xml"))) {
                return dir;
            }
        }
        return start;
    }

    private static GeneratorConfig loadConfig(String profile, String configPath, Path root)
            throws IOException {
        Map<String, Object> data;
        if (configPath != null) {
            Path path = root.resolve(configPath);
            if (!Files.exists(path)) {
                path = Path.of(configPath);
            }
            data = readYamlFile(path);
        } else {
            data = readProfileYaml(profile, root);
        }

        Object nested = data.get("generator");
        if (nested instanceof Map) {
            data = asMap(nested);
        }

        GeneratorConfig cfg = new GeneratorConfig();
        cfg.setSeed(getLong(data, cfg.getSeed(), "seed"));
        cfg.setYear((int) getLong(data, cfg.getYear(), "year"));
        cfg.setL((int) getLong(data, cfg.getL(), "l"));
        cfg.setG1((int) getLong(data, cfg.getG1(), "g1"));
        cfg.setDelta((int) getLong(data, cfg.getDelta(), "delta"));
        cfg.setJuniorCount((int) getLong(data, cfg.getJuniorCount(), "junior-count", "juniorCount"));
        cfg.setHighCount((int) getLong(data, cfg.getHighCount(), "high-count", "highCount"));
        cfg.setStudentCount((int) getLong(data, cfg.getStudentCount(), "student-count", "studentCount"));
        cfg.setPlanTotal((int) getLong(data, cfg.getPlanTotal(), "plan-total", "planTotal"));
        cfg.setScoreMean(getDouble(data, cfg.getScoreMean(), "score-mean", "scoreMean"));
        cfg.setScoreStd(getDouble(data, cfg.getScoreStd(), "score-std", "scoreStd"));
        cfg.setOutputFile(getString(data, cfg.getOutputFile(), "output-file", "outputFile"));
        return cfg;
    }

    private static Map<String, Object> readProfileYaml(String profile, Path root) throws IOException {
        String relative = "generator/generator-" + profile + ".yml";
        Path[] candidates = {
                root.resolve("backend/src/main/resources").resolve(relative),
                root.resolve("src/main/resources").resolve(relative)
        };
        for (Path candidate : candidates) {
            if (Files.exists(candidate)) {
                return readYamlFile(candidate);
            }
        }

        String resource = "/" + relative;
        try (InputStream in = DataGenerator.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new FileNotFoundException("找不到生成器配置：" + candidates[0]
                        + "（或 classpath:" + resource + "）");
            }
            try (Reader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                return asMap(new Yaml().load(reader));
            }
        }
    }

    private static Map<String, Object> readYamlFile(Path path) throws IOException {
        if (!Files.exists(path)) {
            throw new FileNotFoundException("配置文件不存在：" + path.toAbsolutePath());
        }
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) {
            return asMap(new Yaml().load(reader));
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value) {
        if (value instanceof Map) {
            return (Map<String, Object>) value;
        }
        return Map.of();
    }

    private static Object first(Map<String, Object> data, String... keys) {
        for (String key : keys) {
            if (data.containsKey(key)) {
                return data.get(key);
            }
        }
        return null;
    }

    private static long getLong(Map<String, Object> data, long defaultValue, String... keys) {
        Object value = first(data, keys);
        if (value instanceof Number number) {
            return number.longValue();
        }
        if (value != null) {
            try {
                return Long.parseLong(value.toString().trim());
            } catch (NumberFormatException ignored) {
                // 回退默认值
            }
        }
        return defaultValue;
    }

    private static double getDouble(Map<String, Object> data, double defaultValue, String... keys) {
        Object value = first(data, keys);
        if (value instanceof Number number) {
            return number.doubleValue();
        }
        if (value != null) {
            try {
                return Double.parseDouble(value.toString().trim());
            } catch (NumberFormatException ignored) {
                // 回退默认值
            }
        }
        return defaultValue;
    }

    private static String getString(Map<String, Object> data, String defaultValue, String... keys) {
        Object value = first(data, keys);
        if (value == null) {
            return defaultValue;
        }
        String text = value.toString().trim();
        return text.isEmpty() ? defaultValue : text;
    }

    private static void validate(GeneratorConfig cfg) {
        if (cfg.getJuniorCount() <= 0 || cfg.getHighCount() <= 0 || cfg.getStudentCount() <= 0) {
            throw new IllegalArgumentException("junior/high/student 数量必须大于 0");
        }
        if (cfg.getPlanTotal() <= 0) {
            throw new IllegalArgumentException("plan-total 必须大于 0");
        }
        if (cfg.getG1() <= 0 || cfg.getDelta() < 0 || cfg.getL() < 0) {
            throw new IllegalArgumentException("g1/delta/l 取值非法");
        }
    }

    // ------------------------------------------------------------------
    // SQL 输出
    // ------------------------------------------------------------------

    private static String num(long value) {
        return Long.toString(value);
    }

    private static String q(String text) {
        return "'" + text.replace("\\", "\\\\").replace("'", "''") + "'";
    }

    private record JuniorRow(String id, String name) {
    }

    private record HighRow(String id, String name, int gradeType, int recruitBatch) {
    }

    private record StudentRow(long id, String name, String juniorId, int score, int tieRank) {
    }

    private record PlanRow(long id, String highSchoolId, int batch, int category, int quota,
                           Integer controlLine) {
    }

    private record RawStudent(String name, int score) {
    }

    /**
     * 分批写出 INSERT：每 {@value #INSERT_CHUNK} 行一条语句，避免超大单语句。
     */
    private static final class SqlWriter implements AutoCloseable {

        private final BufferedWriter out;
        private final List<String> rows = new ArrayList<>(INSERT_CHUNK);
        private String insertHead;

        private SqlWriter(Path file) throws IOException {
            this.out = Files.newBufferedWriter(file, StandardCharsets.UTF_8);
        }

        private void raw(String text) throws IOException {
            flush();
            out.write(text);
        }

        private void insertInto(String table, String columns) throws IOException {
            flush();
            insertHead = "INSERT INTO `" + table + "` (" + columns + ") VALUES\n";
        }

        private void row(String values) throws IOException {
            rows.add(values);
            if (rows.size() >= INSERT_CHUNK) {
                flush();
            }
        }

        private void flush() throws IOException {
            if (rows.isEmpty()) {
                return;
            }
            out.write(insertHead);
            for (int i = 0; i < rows.size(); i++) {
                if (i > 0) {
                    out.write(",\n");
                }
                out.write("(");
                out.write(rows.get(i));
                out.write(")");
            }
            out.write(";\n\n");
            rows.clear();
        }

        @Override
        public void close() throws IOException {
            flush();
            out.close();
        }
    }
}

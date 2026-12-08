package com.gzhu.admission.generator;

/**
 * 数据生成器配置（P0-3）。
 *
 * <p>字段与 backend/src/main/resources/generator/generator-{small,large}.yml 一一对应。
 * 生成结果的可复现性由 seed 保证（R-I07：虚构数据可重复生成，保存随机种子或生成配置），
 * 同一 seed + 同一配置两次运行必须产出逐字节一致的 SQL。</p>
 */
public class GeneratorConfig {

    /** 随机种子（决定全部随机数据） */
    private long seed = 20261119L;

    /** 年度，写入各表 year 列 */
    private int year = 2026;

    /** 全市公办高中最低控制线 L（R-B01，默认 492） */
    private int l = 492;

    /** 第一梯度线 G1（R-B02，默认 712） */
    private int g1 = 712;

    /** 梯度间隔 Delta（R-B03，默认 40） */
    private int delta = 40;

    /** 初中数量 */
    private int juniorCount = 2;

    /** 高中数量 */
    private int highCount = 4;

    /** 考生数量 */
    private int studentCount = 20;

    /** 每所高中总计划数（R-C01 切分基数，默认 400） */
    private int planTotal = 400;

    /** 随机总分均值（正态分布） */
    private double scoreMean = 560.0;

    /** 随机总分标准差（正态分布） */
    private double scoreStd = 90.0;

    /** 输出 SQL 文件路径（相对仓库根目录） */
    private String outputFile = "sql/03-sample-data.sql";

    public long getSeed() {
        return seed;
    }

    public void setSeed(long seed) {
        this.seed = seed;
    }

    public int getYear() {
        return year;
    }

    public void setYear(int year) {
        this.year = year;
    }

    public int getL() {
        return l;
    }

    public void setL(int l) {
        this.l = l;
    }

    public int getG1() {
        return g1;
    }

    public void setG1(int g1) {
        this.g1 = g1;
    }

    public int getDelta() {
        return delta;
    }

    public void setDelta(int delta) {
        this.delta = delta;
    }

    public int getJuniorCount() {
        return juniorCount;
    }

    public void setJuniorCount(int juniorCount) {
        this.juniorCount = juniorCount;
    }

    public int getHighCount() {
        return highCount;
    }

    public void setHighCount(int highCount) {
        this.highCount = highCount;
    }

    public int getStudentCount() {
        return studentCount;
    }

    public void setStudentCount(int studentCount) {
        this.studentCount = studentCount;
    }

    public int getPlanTotal() {
        return planTotal;
    }

    public void setPlanTotal(int planTotal) {
        this.planTotal = planTotal;
    }

    public double getScoreMean() {
        return scoreMean;
    }

    public void setScoreMean(double scoreMean) {
        this.scoreMean = scoreMean;
    }

    public double getScoreStd() {
        return scoreStd;
    }

    public void setScoreStd(double scoreStd) {
        this.scoreStd = scoreStd;
    }

    public String getOutputFile() {
        return outputFile;
    }

    public void setOutputFile(String outputFile) {
        this.outputFile = outputFile;
    }
}

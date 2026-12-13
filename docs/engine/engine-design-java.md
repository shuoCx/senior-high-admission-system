# 引擎技术方案（B 展开版）

这是基于 A 起草的 `engine-design.md` 骨架，展开的 Java 设计说明。以下针对组长提出的“待展开区”5项内容进行详细设计：

## 1. DTO 精确字段与比较器
纯内存算法需要以下数据结构（类）：
- **Student (考生)**：包含 `String id`(学号), `String juniorId`(初中), `int score`(分数), `int tieRank`(同分序号), `boolean isAdmitted`(是否已录取)。
- **Plan (计划)**：包含 `String planId`, `String schoolId`, `int batch`(批次), `int remainQuota`(剩余名额)。
- **Choice (志愿)**：包含 `Student student`, `int batch`, `int order`(志愿顺序), `String schoolId`。
- **Quota (二批名额行)**：包含 `String planId`, `String juniorId`, `int remainQuota`。

核心排序比较器逻辑（代码示意）：
```java
if (s1.score != s2.score) {
    return s2.score - s1.score; // 分数降序
} else {
    return s1.tieRank - s2.tieRank; // 同分序号升序
}

## 2. plans 分组的性能结构
采用预索引结构：Map<String, Plan> planMap （通过 schoolId + batch 快速找到计划）。
使用嵌套 HashMap 结构进行考生分组：
Map<Integer, Map<Integer, Map<String, List<Student>>>>
对应层级：[梯度] -> [志愿序号] -> [学校ID] -> [考生列表]。

## 3. 池的增量维护 vs 每轮重建
W15阶段策略：采取每轮重建策略。每次进入新轮次前，遍历过滤掉已被录取的考生。15万数据的性能瓶颈留待 W16 优化。

## 4. 末位信息缓存
在 admit() 录取时，直接在内存中记录当前考生的分数和志愿号，作为该计划的当前“末位信息”，免去 skip 时的反查。

## 5. 异常输入的枚举与报错信息
定义 EngineException，包含如 DUPLICATE_STUDENT（重复考生）、INVALID_SCORE（非法分数）等枚举值，在 3.0 输入校验阶段抛出。

补充说明（StateWriter 调用点）
初始化：initBalances()，运行前调用，将余额设为初始值。

录取：admit()，修改内存余额后，传递当前余额值给 C。

落选：skip()，记录落选原因和当时余额，供 G 查询。

结转：transfer()，一批转三批；transferBatch()，二批汇总后转三批。

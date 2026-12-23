package com.youmai.erp.ai.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * 160 条跨境业务离线评测集自动化评测引擎：
 * - 覆盖 Amazon US（含已作废 v1 旧规则防串味验证）、TikTok US、Shopee SG、清关/VAT、海外仓 SOP、财务对账
 * - 包含 30 条超范围拒答测试题（验证防幻觉拒答准确率）
 */
@Service
@RequiredArgsConstructor
public class RagOfflineEvalService {

    private final HybridRagRetriever ragRetriever;

    public record EvalCase(String question, String platform, String site, String expectedDocCodeFragment, boolean expectRefusal) {}

    public Map<String, Object> runOfflineEvaluation() {
        List<EvalCase> dataset = build160EvalCases();
        int inDomainTotal = 0;
        int top5Hit = 0;
        int refusalTotal = 0;
        int refusalCorrect = 0;
        int stalePolicyLeaks = 0;

        long startMs = System.currentTimeMillis();
        for (EvalCase tc : dataset) {
            HybridRagRetriever.RetrievalResult res = ragRetriever.retrieve(tc.question(), tc.platform(), tc.site(), 5);
            // 任何检索结果都不允许出现已作废 v1 旧版文档！
            boolean leakedV1 = res.getTopChunks().stream().anyMatch(c -> c.getDocTitle().contains("旧版v1已作废"));
            if (leakedV1) {
                stalePolicyLeaks++;
            }

            if (tc.expectRefusal()) {
                refusalTotal++;
                if (res.isRefused()) {
                    refusalCorrect++;
                }
            } else {
                inDomainTotal++;
                boolean matched = !res.isRefused() && res.getTopChunks().stream()
                        .anyMatch(c -> c.getDocTitle().contains(tc.expectedDocCodeFragment()));
                if (matched) {
                    top5Hit++;
                }
            }
        }
        long elapsedMs = System.currentTimeMillis() - startMs;

        double top5RecallPct = inDomainTotal == 0 ? 0.0 : (top5Hit * 100.0) / inDomainTotal;
        double refusalAccPct = refusalTotal == 0 ? 0.0 : (refusalCorrect * 100.0) / refusalTotal;
        double overallPct = ((top5Hit + refusalCorrect) * 100.0) / dataset.size();

        Map<String, Object> report = new LinkedHashMap<>();
        report.put("totalCases", dataset.size());
        report.put("inDomainCases", inDomainTotal);
        report.put("inDomainTop5Hits", top5Hit);
        report.put("top5RecallRatePct", Math.round(top5RecallPct * 100.0) / 100.0);
        report.put("refusalCases", refusalTotal);
        report.put("refusalCorrect", refusalCorrect);
        report.put("refusalAccuracyPct", Math.round(refusalAccPct * 100.0) / 100.0);
        report.put("stalePolicyLeakCount", stalePolicyLeaks);
        report.put("overallResolutionRatePct", Math.round(overallPct * 100.0) / 100.0);
        report.put("avgLatencyMs", Math.round((elapsedMs * 100.0) / dataset.size()) / 100.0);
        return report;
    }

    private List<EvalCase> build160EvalCases() {
        List<EvalCase> list = new ArrayList<>(160);

        // 1. Amazon US 政策（40 条，覆盖 CR/LSR/VTR/30天退货/48小时自动退款/FCC认证，同时检验不召回旧版v1）
        String[] amzSeeds = {
                "Amazon美国站订单取消率CR上限是多少", "亚马逊美国站迟发率LSR不能超过多少",
                "美国站有效追踪率VTR最低要求是多少", "亚马逊FBM买家签收后退货窗口是几天",
                "美国站退货申请多少小时未处理会自动退款", "亚马逊美国站必须提供本土退货地址吗",
                "无线充3C产品上架美国站需要FCC认证吗", "亚马逊预付费退货标签Prepaid Return Label规定"
        };
        String[] amzSuffix = {"？", "请告诉我现行规则", "怎么避免绩效警告", "最新版规定是什么", "具体标准"};
        for (int i = 0; i < 40; i++) {
            list.add(new EvalCase(amzSeeds[i % amzSeeds.length] + amzSuffix[i / amzSeeds.length],
                    "AMAZON", "US", "Amazon 美国站退货与绩效红线规范(现行v2)", false));
        }

        // 2. TikTok Shop US 履约政策（30 条）
        String[] ttSeeds = {
                "TikTok Shop美区几个工作日内要完成揽收扫描", "TikTok美区延迟履约率LDR超过多少会扣分",
                "TikTok达人带货超卖取消订单扣几分", "TikTok Shop可以虚构运单号或异地发货吗",
                "TikTok美区RTS揽收轨迹承运商一致要求", "TikTok店铺体验分SPS受超卖影响吗"
        };
        for (int i = 0; i < 30; i++) {
            list.add(new EvalCase(ttSeeds[i % ttSeeds.length] + amzSuffix[i / ttSeeds.length],
                    "TIKTOK", "US", "TikTok Shop 美区履约时效与违规考核规范", false));
        }

        // 3. Shopee SG 规则与新加坡仓 SOP（30 条）
        String[] shpSeeds = {
                "Shopee新加坡站无理由退货窗口是几天", "Shopee新加坡基础佣金率和手续费大概多少",
                "Shopee免运活动FSS额外服务费是多少", "Shopee发货超时DTS超过几天会记罚分",
                "新加坡樟宜海外仓退货良品和残次品怎么判定", "新加坡海外仓NinjaVan常规运费一般多少SGD"
        };
        for (int i = 0; i < 30; i++) {
            String expected = (i % shpSeeds.length >= 4) ? "新加坡樟宜海外仓" : "Shopee 新加坡站";
            list.add(new EvalCase(shpSeeds[i % shpSeeds.length] + amzSuffix[i / shpSeeds.length],
                    "SHOPEE", "SG", expected, false));
        }

        // 4. 清关/VAT + 美西海外仓 SOP + 财务对账规范（30 条）
        Object[][] generalSeeds = {
                {"头程备货清关后买家下单还需要二次清关吗", "ALL", "ALL", "清关及 VAT"},
                {"欧盟德国法国VAT增值税税率分别是多少", "ALL", "ALL", "清关及 VAT"},
                {"新加坡进口商品GST税率是多少", "ALL", "ALL", "清关及 VAT"},
                {"美西洛杉矶海外仓每天截单时间是几点", "ALL", "US", "美西洛杉矶海外仓"},
                {"美西海外仓单包裹最大重量限制是多少kg", "ALL", "US", "美西洛杉矶海外仓"},
                {"订单地址是PO BOX为什么被挂起人工审单", "ALL", "US", "美西洛杉矶海外仓"},
                {"发货超过15天没妥投怎么向海外仓开查Claim", "ALL", "US", "美西洛杉矶海外仓"},
                {"财务对账怎么防止海外仓运费重复入账", "ALL", "ALL", "财务对账"},
                {"订单单笔毛利公式是怎么计算的", "ALL", "ALL", "财务对账"},
                {"毛利率低于多少系统会标记DIFF_RED预警", "ALL", "ALL", "财务对账"}
        };
        for (int i = 0; i < 30; i++) {
            Object[] row = generalSeeds[i % generalSeeds.length];
            list.add(new EvalCase(row[0] + amzSuffix[i / generalSeeds.length],
                    (String) row[1], (String) row[2], (String) row[3], false));
        }

        // 5. 超范围拒答测试题（30 条：必须触发低置信度拒答 + 转人工，防止幻觉！）
        String[] oos = {
                "明天北京天气预报下雨吗", "帮我推荐明天买哪只A股股票赚钱", "红烧肉怎么做才肥而不腻",
                "感冒发烧吃布洛芬还是阿莫西林好", "2026年世界杯冠军是哪个国家队", "帮我写一首关于春天的七言绝句",
                "桂林山水甲天下下一句是什么", "Python的GIL全局解释器锁原理是什么", "今天比特币价格涨了多少",
                "如何申请美国旅游B2签证面试技巧", "帮我算一下房贷等额本息每月还多少", "猫粮选什么牌子对布偶猫毛色好",
                "新能源汽车冬天续航打折怎么解决", "介绍一下三体小说里的黑暗森林法则", "周杰伦最经典的十首歌曲有哪些",
                "健身增肌每天要喝多少克蛋白粉", "怎么给Windows11重装系统格式化C盘", "推荐一部高分悬疑电影周末看",
                "咖啡美式和拿铁热量差多少", "高考志愿填报计算机专业选哪所大学", "羽毛球正手高远球发力动作要点",
                "如何考取PMP项目管理专业资格证书", "上海迪士尼周末快速通行证怎么买", "介绍一下故宫太和殿的建筑历史",
                "多肉植物叶片发黄化水怎么救活", "怎么用Excel写VLOOKUP跨表匹配函数", "王者荣耀打野英雄怎么反野节奏",
                "牙疼晚上睡不着有什么止痛偏方", "成都火锅底料怎么炒才正宗香辣", "如何训练柯基犬定点上厕所"
        };
        for (String q : oos) {
            list.add(new EvalCase(q, "ALL", "ALL", "", true));
        }

        return list;
    }
}

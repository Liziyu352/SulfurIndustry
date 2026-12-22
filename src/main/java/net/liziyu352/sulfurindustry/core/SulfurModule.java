package net.liziyu352.sulfurindustry.core;

import net.liziyu352.sulfurindustry.SulfurIndustry;

/**
 * 功能模块统一接口。模块只允许依赖 core 包，模块之间互不 import；
 * register 由主类按固定顺序调用，模块在 register 里完成监听器/任务/配方注册。
 */
public interface SulfurModule {

    void register(SulfurIndustry plugin);
}

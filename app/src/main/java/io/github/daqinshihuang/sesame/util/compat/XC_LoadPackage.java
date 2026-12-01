package io.github.daqinshihuang.sesame.util.compat;

/**
 * 框架无关的 LoadPackage 参数，由 LibXposedEntry 或 LegacyEntry 填充后交给 ApplicationHook。
 */
public class XC_LoadPackage {

    public static class LoadPackageParam {
        public String packageName;
        public String processName;
        public ClassLoader classLoader;
    }
}

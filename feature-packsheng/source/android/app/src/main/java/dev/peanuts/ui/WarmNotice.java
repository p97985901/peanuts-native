// PEANUTS: The in-game "Preparing graphics" notice (dev.peanuts.ui.WarmNotice)
package dev.peanuts.ui;

/**
 * 游戏内“正在准备图形管线”提示（pure Java：dm/tools/tests/test_android_warmnotice.py 在 JVM 上运行测试）。
 * 开启后台管线编译（DM_VK_PSO_ASYNC）时，宿主会跳过管线尚未就绪的绘制，因此在首次运行期间部分画面可能会暂时缺失。
 * Native.warmStatus() 返回当前正在等待编译完成的管线数量；0 表示无等待，-1 表示当前宿主不支持此状态。
 */
public final class WarmNotice {
    private WarmNotice() {}

    /** 是否应当显示提示 */
    public static boolean shown(int waiting) { return waiting > 0; }

    /** 是否继续轮询（-1 表示宿主不支持该接口） */
    public static boolean poll(int waiting) { return waiting >= 0; }

    /** 指定剩余等待管线数量对应的提示文本 */
    public static String text(int waiting) {
        return "正在准备图形资源：剩余 " + waiting + " 条管线。就绪前部分画面可能暂时缺失（仅首次运行）。";
    }
}

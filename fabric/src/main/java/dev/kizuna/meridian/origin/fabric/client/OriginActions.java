package dev.kizuna.meridian.origin.fabric.client;

import java.util.function.Consumer;
import java.util.function.IntConsumer;

/**
 * 出身界面能向服务端提的两件事：选定一个出身，或者这一批不要、重新抽。
 * 结果都由服务端定；界面只管发出去，等新的候选回来。
 *
 * @param choose 选定，参数是出身 ID
 * @param reroll 重新抽，参数是界面眼下摆着的是第几批
 */
public record OriginActions(Consumer<String> choose, IntConsumer reroll) { }

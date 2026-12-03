# Kizuna 经脉出身

Minecraft 26.2 Fabric 附属：玩家第一次进世界时抽几个出身、从里面选定一个，定了以后游戏里没有办法改。
每个出身带一份天赋和一份天生的麻烦。本仓只管「有哪些出身、谁选了哪个」：出身写在数据包里，
天赋和麻烦怎么兑现由管那块机制的附属各自登记实现，本仓不带任何具体天赋。

行为、数据格式、登记接口、指令、配置和验证记录统一维护在 [Wiki](docs/wiki/Home.md)。

原创部分采用 [PolyForm Noncommercial 1.0.0](LICENSE)，第三方依赖见 [许可说明](THIRD_PARTY_NOTICES.md)。

## 构建与测试

不需要维护者用的 kz 脚本。装好 JDK 25，把 [Kizuna-Meridian-Mod-Framework](https://github.com/Kizunad/Kizuna-Meridian-Mod-Framework) 和本仓克隆到同一个目录，在本仓目录运行：

```sh
python3 ../Kizuna-Meridian-Mod-Framework/scripts/siblings.py
./gradlew test
```

`siblings.py` 克隆缺的兄弟仓，并编好编译时要读的别的仓 JAR。GameTest、客户端验收和提 PR 的约定见[参与开发](https://github.com/Kizunad/Kizuna-Meridian-Mod-Framework/blob/main/CONTRIBUTING.md)。

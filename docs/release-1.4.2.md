# xensms 1.4.2

包名：`autos.xen.xensms`。备用安卓机插卡短信转发工具，基于 Fossify Messages / 2756826865 android-sms-forwarder 的 GPL-3.0 fork 深度重构。

## 这版更新
- 全面去品牌化：关于页/帮助页移除原作者 QQ 群、酷安主页入口，仓库链接全部指向 xtcercn/xensms
- 应用内名称统一为 xensms（通知、后台服务、验证码填充服务）
- FAQ 修正包名为 autos.xen.xensms
- 清理上游 fastlane 元数据、workflows、Issue 模板残留

## 升级须知
- 旧 debug 签名版需先导出配置、卸载旧版，再装本版并导入配置；正式签名版之间可直接覆盖升级。
- 配置备份可能含通道密钥，请勿发到公开群或工单。

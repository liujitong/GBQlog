# LoTW / TQSL 中国省份与 CQ/ITU 分区

## TQSL 认什么

TQSL 的 Station Location 里，中国省份字段是：

```text
CN_PROVINCE = 两字母代码
```

例如：

```text
Hebei      → HE
Heilongjiang → HL
Jiangxi    → JX
```

不是中文“河北省”。

TQSL 的 `config.xml` 还为每个省定义了允许的 ITU/CQ 组合（格式 `ITU:CQ`）：

| 省份 | 代码 | ITU:CQ |
| --- | --- | --- |
| 河北 | HE | 44:24 |
| 黑龙江 | HL | 33:24 |
| 江西 | JX | 44:24 |
| 北京 | BJ | 44:24 |
| 四川 | SC | 43:24 |
| 内蒙古 | NM | 33:23 / 43:23 / 44:23 |
| 广西 | GX | 43:24 / 44:24 |
| 新疆 | XJ | 42:23 / 43:23 |

GBQlog 已按这张表自动选：

- 单组合省份直接使用；
- 多组合省份保留台站已填的合法组合，否则取 TQSL 列表中的第一个合法值；
- 台站省份为空时，尝试按呼号推断省份代码。

## GBQlog 上传 LoTW 时

GBQlog 不调用 TQSL，而是自己生成 TQ8。TQ8 的台站记录会写：

```text
<CN_PROVINCE:2>HE
<CQZ:2>24
<ITUZ:2>44
<GRIDSQUARE:6>OM99xx
```

签名串里也按 TQSL 的顺序包含省份代码、CQ、网格、ITU。

## 导出的 ADIF 怎么存

需要区分两个概念：

- `STATE` / `CN_PROVINCE` 在 ADIF QSO 记录里是**对方台站**的行政区；
- 自己台站的省份属于 **TQSL Station Location**，不是每条 QSO 的字段。

ADIF 没有标准字段让每条 QSO 携带“我的中国省份”。因此：

- GBQlog 导出的 ADIF 不会把中国省份塞进 `STATE`，避免被 LoTW/Wavelog 当成对方州省；
- 自己上传 LoTW 时，GBQlog 生成的 TQ8 已包含 `CN_PROVINCE/CQZ/ITUZ`，无需手工处理；
- 如果把导出的 ADIF 交给外部 TQSL 签名，需要在 TQSL 里先建好对应 Station Location：
  - Callsign；
  - DXCC = China；
  - Grid；
  - CQ Zone；
  - ITU Zone；
  - Province = 对应代码（如 HE）。

## 结论

- 用 GBQlog 内置 LoTW 上传：省份/CQ/ITU 自动带，不需要设置 TQSL；
- 用外部 TQSL：ADIF 里不写“我的省份”，在 Station Location 里选中国省份和分区。这样不会产生非法 ADIF 字段，也符合 TQSL 的实际读取逻辑。
#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
生成 DXCC 实体资源文件（仓库内一次性脚本，产物已提交，改数据时重跑）：

  backend/src/main/resources/dxcc/entity-codes.csv   实体英文名 -> ARRL DXCC 编号
  backend/src/main/resources/dxcc/entity-names-zh.tsv 编号 + 英文名 + 标准中文名

数据来源：
  - 编号：ADIF 3.1.4 规范里的 DXCC Entity Code Enumeration（权威，含已删除实体）
  - 中文名：以《DXCC 国家（地区）中文名称对照表》口径为准，港澳台统一写
    「中国香港 / 中国澳门 / 中国台湾」，中国大陆写「中国」，
    南海诸岛用「黄岩岛 / 东沙群岛 / 南沙群岛」等中文正名。

用法：python tools/gen_dxcc_names.py
"""
import csv
import os
import re

HERE = os.path.dirname(os.path.abspath(__file__))
RES = os.path.join(HERE, "..", "backend", "src", "main", "resources", "dxcc")

# 已删除实体沿用其继承实体的编号：它们只作历史别名，不新增 DXCC 计数
CODE_FIX = {
    "ITU HQ": 117,
    "United Nations HQ": 289,
    "Vienna Intl Ctr": 206,          # 2015 年并入奥地利
    "Cocos (Keeling) Islands": 38,
    "Norfolk Island": 189,
    "Amsterdam & St. Paul Is.": 10,
    "Glorioso Islands": 99,
    "Juan de Nova, Europa": 124,
    "Juan Fernandez Islands": 125,
    "San Felix & San Ambrosio": 217,
    "Kerguelen Islands": 131,
    "St. Peter & St. Paul": 253,
    "Rotuma Island": 460,
    "UK Base Areas on Cyprus": 283,
    "African Italy": 248,            # 已删除，继承意大利
    "Sicily": 248,                   # 已删除，继承意大利
    "Bear Island": 259,              # 已删除，继承斯瓦尔巴
    "Shetland Islands": 279,         # 已删除，继承苏格兰
}

# 自动映射（ISO + babel）不准或需要统一口径的条目
ZH_OVERRIDE = {
    "China": "中国",
    "Hong Kong": "中国香港",
    "Macao": "中国澳门",
    "Taiwan": "中国台湾",
    "Dominican Republic": "多米尼加",
    "United Arab Emirates": "阿联酋",
    "Cote d'Ivoire": "科特迪瓦",
    "Kingdom of Eswatini": "斯威士兰",
    "Cabo Verde": "佛得角",
    "Timor - Leste": "东帝汶",
    "Czech Republic": "捷克",
    "Netherlands": "荷兰",
    "Vatican City": "梵蒂冈",
}

# 自动映射覆盖不到的 134 个地区 / 属地 / 特殊实体
ZH_MANUAL = {
    "African Italy": "非洲意大利",
    "Agalega & St. Brandon": "阿加莱加和圣布兰登群岛",
    "Aland Islands": "奥兰群岛",
    "Alaska": "阿拉斯加",
    "Amsterdam & St. Paul Is.": "阿姆斯特丹和圣保罗群岛",
    "Andaman & Nicobar Is.": "安达曼和尼科巴群岛",
    "Annobon Island": "安诺本岛",
    "Ascension Island": "阿森松岛",
    "Asiatic Russia": "亚洲俄罗斯",
    "Asiatic Turkey": "亚洲土耳其",
    "Austral Islands": "奥斯特拉尔群岛",
    "Aves Island": "阿维斯岛",
    "Azores": "亚速尔群岛",
    "Baker & Howland Islands": "贝克和豪兰群岛",
    "Balearic Islands": "巴利阿里群岛",
    "Banaba Island": "巴纳巴岛",
    "Bear Island": "熊岛",
    "Bonaire": "博奈尔",
    "Bosnia-Herzegovina": "波斯尼亚和黑塞哥维那",
    "Bouvet": "布韦岛",
    "Brunei Darussalam": "文莱",
    "Canary Islands": "加那利群岛",
    "Central Kiribati": "中基里巴斯",
    "Ceuta & Melilla": "休达和梅利利亚",
    "Chagos Islands": "查戈斯群岛",
    "Chatham Islands": "查塔姆群岛",
    "Chesterfield Islands": "切斯特菲尔德群岛",
    "Clipperton Island": "克利珀顿岛",
    "Cocos Island": "科科斯岛",
    "Conway Reef": "康威礁",
    "Corsica": "科西嘉",
    "Crete": "克里特",
    "Crozet Island": "克罗泽群岛",
    "Curacao": "库拉索",
    "Dem. Rep. of the Congo": "刚果民主共和国",
    "Desecheo Island": "德塞切奥岛",
    "Dodecanese": "佐泽卡尼索斯",
    "Ducie Island": "杜西岛",
    "East Malaysia": "东马来西亚",
    "Easter Island": "复活节岛",
    "Eastern Kiribati": "东基里巴斯",
    "England": "英格兰",
    "European Russia": "欧洲俄罗斯",
    "European Turkey": "欧洲土耳其",
    "Falkland Islands": "福克兰群岛",
    "Fernando de Noronha": "费尔南多迪诺罗尼亚",
    "Franz Josef Land": "法兰士约瑟夫地群岛",
    "Galapagos Islands": "加拉帕戈斯群岛",
    "Glorioso Islands": "格洛里厄斯群岛",
    "Guantanamo Bay": "关塔那摩湾",
    "Hawaii": "夏威夷",
    "Heard Island": "赫德岛",
    "ITU HQ": "国际电信联盟总部",
    "Jan Mayen": "扬马延岛",
    "Johnston Island": "约翰斯顿岛",
    "Juan Fernandez Islands": "胡安·费尔南德斯群岛",
    "Juan de Nova, Europa": "胡安·德诺瓦和欧罗巴岛",
    "Kaliningrad": "加里宁格勒",
    "Kerguelen Islands": "凯尔盖朗群岛",
    "Kermadec Islands": "克马德克群岛",
    "Kure Island": "库雷岛",
    "Lakshadweep Islands": "拉克沙群岛",
    "Lord Howe Island": "豪勋爵岛",
    "Macquarie Island": "麦夸里岛",
    "Madeira Islands": "马德拉群岛",
    "Malpelo Island": "马尔佩洛岛",
    "Mariana Islands": "马里亚纳群岛",
    "Market Reef": "马凯特礁",
    "Marquesas Islands": "马克萨斯群岛",
    "Mellish Reef": "梅利什礁",
    "Micronesia": "密克罗尼西亚",
    "Midway Island": "中途岛",
    "Minami Torishima": "南鸟岛",
    "Mount Athos": "阿索斯山",
    "N.Z. Subantarctic Is.": "新西兰亚南极群岛",
    "Navassa Island": "纳瓦萨岛",
    "North Cook Islands": "北库克群岛",
    "Northern Ireland": "北爱尔兰",
    "Ogasawara": "小笠原群岛",
    "Palestine": "巴勒斯坦",
    "Palmyra & Jarvis Islands": "帕尔迈拉和贾维斯群岛",
    "Peter 1 Island": "彼得一世岛",
    "Pitcairn Island": "皮特凯恩群岛",
    "Pr. Edward & Marion Is.": "爱德华王子和马里恩群岛",
    "Pratas Island": "东沙群岛",
    "Republic of Kosovo": "科索沃",
    "Republic of the Congo": "刚果共和国",
    "Reunion Island": "留尼汪",
    "Revillagigedo": "雷维亚希赫多群岛",
    "Rodriguez Island": "罗德里格斯岛",
    "Rotuma Island": "罗图马岛",
    "Saba & St. Eustatius": "萨巴和圣尤斯特歇斯",
    "Sable Island": "塞布尔岛",
    "San Andres & Providencia": "圣安德烈斯和普罗维登西亚",
    "San Felix & San Ambrosio": "圣费利克斯和圣安布罗西奥",
    "Sardinia": "撒丁岛",
    "Scarborough Reef": "黄岩岛",
    "Scotland": "苏格兰",
    "Shetland Islands": "设得兰群岛",
    "Sicily": "西西里",
    "Sint Maarten": "荷属圣马丁",
    "South Cook Islands": "南库克群岛",
    "South Georgia Island": "南乔治亚岛",
    "South Orkney Islands": "南奥克尼群岛",
    "South Sandwich Islands": "南桑威奇群岛",
    "South Shetland Islands": "南设得兰群岛",
    "Sov Mil Order of Malta": "马耳他主权军事骑士团",
    "Spratly Islands": "南沙群岛",
    "St. Barthelemy": "圣巴泰勒米",
    "St. Helena": "圣赫勒拿",
    "St. Martin": "法属圣马丁",
    "St. Paul Island": "圣保罗岛",
    "St. Peter & St. Paul": "圣彼得和圣保罗群岛",
    "St. Vincent": "圣文森特",
    "Svalbard": "斯瓦尔巴群岛",
    "Swains Island": "斯温斯岛",
    "Temotu Province": "泰莫图省",
    "The Gambia": "冈比亚",
    "Tokelau Islands": "托克劳群岛",
    "Trindade & Martim Vaz": "特林达迪和马丁瓦斯",
    "Tristan da Cunha & Gough": "特里斯坦-达库尼亚和戈夫岛",
    "Tromelin Island": "特罗姆兰岛",
    "UK Base Areas on Cyprus": "塞浦路斯英属基地",
    "US Virgin Islands": "美属维尔京群岛",
    "United Nations HQ": "联合国总部",
    "Vatican City": "梵蒂冈",
    "Vienna Intl Ctr": "维也纳国际中心",
    "Wake Island": "威克岛",
    "Wales": "威尔士",
    "Wallis & Futuna Islands": "瓦利斯和富图纳群岛",
    "West Malaysia": "西马来西亚",
    "Western Kiribati": "西基里巴斯",
    "Willis Island": "威利斯岛",
}

# 自动映射（pycountry + babel）已覆盖的 212 条；这里只保留真正需要的覆盖，
# 其余在生成时用 babel 现算，产物同样提交，避免脚本依赖运行时网络。
ISO_ALIAS = {
    "Fed. Rep. of Germany": "Germany",
    "Republic of Korea": "South Korea",
    "DPR of Korea": "North Korea",
    "Asiatic Russia": "Russia",
    "European Russia": "Russia",
    "United States": "United States",
    "Cote d'Ivoire": "Cote d'Ivoire",
    "Cabo Verde": "Cabo Verde",
    "Czech Republic": "Czechia",
    "Kingdom of Eswatini": "Eswatini",
    "North Macedonia": "North Macedonia",
    "Republic of the Congo": "Congo - Brazzaville",
    "Dem. Rep. of the Congo": "Congo - Kinshasa",
    "Vatican City": "Vatican City",
    "Palestine": "Palestine",
    "Timor - Leste": "Timor-Leste",
    "Brunei Darussalam": "Brunei",
    "Laos": "Laos",
    "Vietnam": "Vietnam",
    "Syria": "Syria",
    "Iran": "Iran",
    "Moldova": "Moldova",
    "Tanzania": "Tanzania",
    "Bolivia": "Bolivia",
    "Venezuela": "Venezuela",
    "Micronesia": "Micronesia",
    "Turkey": "Turkey",
    "Saint Helena": "Saint Helena",
    "Sao Tome & Principe": "Sao Tome & Principe",
    "St. Kitts & Nevis": "Saint Kitts & Nevis",
    "St. Lucia": "Saint Lucia",
    "St. Pierre & Miquelon": "Saint Pierre & Miquelon",
    "St. Vincent": "Saint Vincent & Grenadines",
    "United Arab Emirates": "United Arab Emirates",
    "Republic of South Sudan": "South Sudan",
    "South Georgia Island": "South Georgia & South Sandwich Islands",
    "Bosnia-Herzegovina": "Bosnia and Herzegovina",
}

DELETED = {
    "African Italy", "Sicily", "Vienna Intl Ctr", "Bear Island", "Shetland Islands",
}


def norm(s):
    s = s.lower().replace("&", " and ")
    s = re.sub(r"\bis\.\b", "islands", s)
    s = re.sub(r"\bi\.\b", "island", s)
    s = s.replace("st.", "saint").replace("st ", "saint ")
    s = re.sub(r"[^a-z0-9 ]", " ", s)
    return re.sub(r"\s+", " ", s).strip()


def auto_zh(names):
    out = {}
    try:
        import pycountry
        from babel import Locale
    except ImportError:
        return out
    zh = Locale.parse("zh_Hans")
    by_norm = {}
    for c in pycountry.countries:
        for attr in ("name", "common_name", "official_name"):
            v = getattr(c, attr, None)
            if v:
                by_norm.setdefault(norm(v), c)
    for name in names:
        if name in ZH_MANUAL or name in ZH_OVERRIDE:
            continue
        target = ISO_ALIAS.get(name, name)
        c = by_norm.get(norm(target))
        if c is None and "&" in name:
            c = by_norm.get(norm(name.replace("&", "and")))
        if c and c.alpha_2 in zh.territories:
            out[name] = zh.territories[c.alpha_2]
    return out


def main():
    codes_path = os.path.join(RES, "entity-codes.csv")
    rows = []
    with open(codes_path, encoding="utf-8-sig") as f:
        for line in f:
            line = line.rstrip("\n")
            if not line.strip() or line.startswith("#") or line.startswith("entity,"):
                continue
            name, code = line.rsplit(",", 1)
            name = name.strip()
            rows.append([name, CODE_FIX.get(name, int(code))])

    names = [n for n, _ in rows]
    auto = auto_zh(names)
    missing = [n for n in names if not (n in ZH_MANUAL or n in ZH_OVERRIDE or n in auto)]
    if missing:
        raise SystemExit("以下实体缺中文名，请在 ZH_MANUAL 里补：" + ", ".join(missing))

    # 1) entity-codes.csv：修正编号
    rows.sort(key=lambda r: (r[1], r[0]))
    with open(codes_path, "w", encoding="utf-8", newline="\n") as f:
        f.write("# DXCC 实体名 -> ARRL DXCC 编号（ADIF <DXCC> 字段用的就是这套编号）\n")
        f.write("# 实体名取自 AD1C 的 cty.dat，编号取自 ARRL / ADIF 3.1.4 官方枚举\n")
        f.write("# 已删除实体沿用继承实体的编号（只作历史别名，不新增 DXCC 计数）\n")
        f.write("entity,code\n")
        for name, code in rows:
            f.write(f"{name},{code}\n")

    # 2) entity-names-zh.tsv：中文名
    tsv_path = os.path.join(RES, "entity-names-zh.tsv")
    with open(tsv_path, "w", encoding="utf-8", newline="\n") as f:
        f.write("# code\tenglish\tchinese\tnote\n")
        f.write("# 中文名以《DXCC 国家（地区）中文名称对照表》口径为准；\n")
        f.write("# 港澳台统一为 中国香港 / 中国澳门 / 中国台湾，中国大陆为 中国，南海诸岛用中文正名。\n")
        for name, code in rows:
            zh = ZH_OVERRIDE.get(name) or ZH_MANUAL.get(name) or auto[name]
            note = "deleted" if name in DELETED else ""
            f.write(f"{code}\t{name}\t{zh}\t{note}\n")

    print(f"已写入 {len(rows)} 个实体")
    print("编号修正：", ", ".join(f"{k}={v}" for k, v in sorted(CODE_FIX.items())))
    print("中文名示例：")
    for name, code in rows:
        if name in ("China", "Hong Kong", "Macao", "Taiwan", "Scarborough Reef",
                    "Pratas Island", "Spratly Islands", "Japan", "United States"):
            print(f"  {code:>3} {name:<22} {ZH_OVERRIDE.get(name) or ZH_MANUAL.get(name) or auto[name]}")


if __name__ == "__main__":
    main()
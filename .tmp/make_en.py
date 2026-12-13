# -*- coding: utf-8 -*-
"""Generate English-UI version of the manual; embedded data stays untouched."""
import re

SRC = r"D:/document/extra/exporttic/空白手册.html"
DST = r"D:/document/extra/exporttic/Tinkers Material Manual EN.html"

s = open(SRC, encoding="utf-8").read()
m = re.search(r'<script[^>]*id="embedded-data"[^>]*>([\s\S]*?)</script>', s)
assert m, "embedded-data not found"
prefix, embedded, suffix = s[:m.start()], m.group(1), s[m.end():]

M = {}
def add(pairs):
    for a, b in pairs.items():
        M[a] = b

# long sentences / templates first (all merged into one map, sorted at the end)
add({
    "tic_materials.json 格式兼容：dumper 导出的材料中 traits 是扁平特性 ID 数组，    各部件对应关系在 trait_groups（{ 部件: [特性ID...] }）里；    手册内部统一使用 traits = { 部件: [特性ID...] }，导入前先归一化":
        "tic_materials.json compatibility: the dumper exports traits as a flat ID array, with per-part mapping in trait_groups ({ part: [traitID...] }); the manual internally uses traits = { part: [traitID...] }, normalized on import",
    "可染色材料（代表物品为 tconstruct:shard（含 meta 变体 tconstruct:shard:N）时按材料色上色）":
        "Colorable material (representative item tconstruct:shard, including meta variants tconstruct:shard:N, is tinted with the material color)",
    "可染色材料（代表物品为 tconstruct:shard）的贴图直接覆盖材料颜色":
        "Colorable material (representative item tconstruct:shard): texture is tinted with the material color",
    "存储键按当前文件地址隔离：同一浏览器打开的不同副本互不共享数据":
        "Storage keys are isolated by file URL: separate copies in the same browser do not share data",
    "折叠状态（内容区各分区 / 部件卡片，localStorage 持久化）":
        "Collapse state (content sections / part cards, persisted in localStorage)",
    "词条引用次数：仅用于词条搜索的已使用 / 未使用筛选":
        "Trait reference count: used only for the Used / Unused filter in trait search",
    "物品贴图：mod:item[:meta] -> mod_item / mod_item(去 meta) / item":
        "Item texture: mod:item[:meta] -> mod_item / mod_item (without meta) / item",
    "词条使用情况开关：绿=显示，灰=隐藏": "Trait usage toggles: green = shown, gray = hidden",
    "每行一条，匹配 ID 或名称，支持 * 通配。":
        "One entry per line; matches ID or name, supports * wildcards.",
    "分类（tool / bow / arrow / armor / universal，逗号分隔）":
        "Categories (tool / bow / arrow / armor / universal, comma-separated)",
    "ID（同时是贴图文件名）": "ID (also the texture filename)",
    "特性（trait 名 / ID）": "Traits (trait name / ID)",
    "关键词（ID / 名称${ui.target === 'material' ? ' / 来源模组' : ' / 描述'}）":
        "Keywords (ID / Name${ui.target === 'material' ? ' / Source Mod' : ' / Description'})",
    "（特性表中没有这个 id）": "(ID not found in the trait list)",
    "（无数据）": "(No data)",
    "被 ${use} 处引用": "Referenced ${use} times",
    "${use} 个物品": "${use} items",
    "特性（${unused} 个未使用）": "Traits (${unused} unused)",
    "${list.length} 个材料": "${list.length} materials",
    "已导入 ${n} 条${KIND_LABEL[imp.kind]}": "Imported ${n} ${KIND_LABEL[imp.kind]}",
    "已导入 ${nImg} 张贴图": "Imported ${nImg} textures",
    "已导入 ${Object.keys(map).length} 条物品译名": "Imported ${Object.keys(map).length} item names",
    "toast('未识别到' + KIND_LABEL[kind] + '数据')": "toast('Unrecognized ' + KIND_LABEL[kind] + ' data')",
    "<h2>导入${KIND_LABEL[imp.kind]} · ${esc(imp.fileName)}</h2>":
        "<h2>Import ${KIND_LABEL[imp.kind]} · ${esc(imp.fileName)}</h2>",
    "<p>共 ${imp.items.length} 条${imp.dropped ? `，另有 ${imp.dropped} 条被名单过滤` : ''}。已选 ${onCount} 条。</p>":
        "<p>${imp.items.length} records${imp.dropped ? ` (${imp.dropped} filtered by lists)` : ''}. ${onCount} selected.</p>",
    "导入所选（${onCount}）": "Import Selected (${onCount})",
    "合并（按 ID 覆盖）": "Merge (overwrite by ID)",
    "新特性 ' + n": "New Trait ' + n",
    "新强化 ' + n": "New Reinforcement ' + n",
    "新材料 ' + n": "New Material ' + n",
    "请输入特性 ID 或名称": "Enter a trait ID or name",
    "请选择或输入部件 ID": "Select or enter a part ID",
    "${m.name || m.id}（${m.id}）": "${m.name || m.id} (${m.id})",
    "不是有效的 xmind/zip": "Not a valid xmind/zip",
    "xmind 中没有 content.json / content.xml": "No content.json / content.xml in xmind",
    "无法识别的导图格式": "Unrecognized map format",
    "解析失败：' + f.name": "Parse failed: ' + f.name",
    "无法识别：' + f.name": "Unrecognized: ' + f.name",
    "导图解析失败：' + err.message": "Map parse failed: ' + err.message",
    "JSON 有误：' + err.message": "Invalid JSON: ' + err.message",
    "该 ID 已存在": "ID already exists",
    "匠魂 Tinkers' Construct": "Tinkers' Construct",
    "匠魂护甲 Construct's Armory": "Construct's Armory",
    "冰与火之歌 Ice and Fire": "Ice and Fire",
    "导入思维导图": "Import Mind Map",
    "未勾选时保留现有值": "Unchecked fields keep their current value",
    "选中当前显示": "Select Shown",
    "拥有该特性的材料": "Materials with This Trait",
    "特性来源模组": "Traits by Mod",
    "强化来源模组": "Reinforcements by Mod",
    "全部来源模组": "All Mods",
    "选择已有贴图": "Select Existing Texture",
    "同名强化": "Same-name Reinforcement", "同名特性": "Same-name Trait",
    "编辑模式": "Edit Mode", "松开以导入": "Release to Import",
    "用于导出独立手册": "for exporting standalone manual",
    "已导入附加内容": "Imported extra content",
    "内置数据解析失败": "Embedded data parse failed",
    "无部件数据": "No part data", "未识别到译名": "No item names recognized",
    "清空名单": "Clear Lists", "清空数据": "Clear Data", "清空所选": "Clear Selected",
    "选择要清除的内容": "Select what to clear", "名单已保存": "Lists saved",
    "导入时生效": "Apply on import", "导出时生效": "Apply on export",
    "保留字段": "Fields to Keep", "替换全部": "Replace All",
    "表格对比": "Compare Table", "清空条件": "Clear Conditions", "清空筛选": "Clear Filters",
    "部件数值筛选": "Part Stat Filter", "搜索对象": "Search Target",
    "全部分类": "All Categories", "任意部件": "Any Part", "添加条件": "Add Condition",
    "选择部件": "Select Part", "添加部件": "Add Part", "删除部件": "Delete Part",
    "上传图片": "Upload Image", "清除贴图": "Clear Texture", "更换图片": "Replace Image",
    "移除图片": "Remove Image", "移除导图": "Remove Map",
    "文字颜色": "Text Color", "代表物品": "Representative Item",
    "删除该材料": "Delete Material", "删除材料": "Delete Material",
    "强化所需物品": "Required Items", "所需物品": "Required Items",
    "部件类型": "Part Types", "部件覆盖": "Part Coverage",
    "手册视图": "Manual View", "部件数值": "Part Stats", "部件特性": "Part Traits",
    "请先选择属性": "Select a stat first", "请填写数值": "Enter a value",
    "贴图已更新": "Texture updated", "导图已导入": "Map imported",
    "导出失败": "Export failed", "已导出独立手册": "Exported standalone manual",
    "思维导图解析": "Mind Map Parsing", "黑白名单": "Allow / Deny Lists",
    "白名单（仅保留这些）": "Allowlist (keep only these)",
    "黑名单（排除这些）": "Denylist (exclude these)",
    "强化物品译名": "Reinforcement Item Names", "贴图文件夹": "Texture Folder",
    "贴图文件": "Texture Files", "附加内容": "Extras", "独立手册": "Standalone Manual",
    "编辑模式": "Edit Mode", "特性表": "Trait List", "全部来源模组": "All Mods",
    "导入图片": "Import Image", "缺少 id": "Missing id", "词条": "Traits",
    "含任意": "Any", "含全部": "All", "不可合成": "Not craftable",
    "不可浇铸": "Not castable", "无数值": "No values", "无结果": "No results",
    "无数据": "No data", "无部件数据": "No part data",
    "个未使用": "unused", "个物品": "items", "个材料": "materials", "张贴图": "textures",
    "条物品译名": "item names", "条被名单过滤": "filtered by lists",
})

# shorter words / phrases
add({
    "匠魂材料手册.html": "Tinkers Material Manual.html",
    "匠魂材料手册": "Tinkers' Material Manual",
    "顶栏": "Top bar", "布局": "Layout", "目录": "Directory", "搜索面板": "Search panel",
    "内容区": "Content", "附加框": "Extra blocks", "强化物品": "Reinforcement items",
    "弹窗": "Modal", "提示": "Toast", "导入": "Import", "材料": "Materials",
    "特性": "Traits", "强化": "Reinforcements", "导出": "Export", "统计": "Stats",
    "新建": "New", "名单": "Lists", "清空": "Clear", "深色": "Dark", "浅色": "Light",
    "护眼": "Eye-care", "搜索": "Search", "筛选": "Filter",
    "模板快照": "Template snapshot", "名称映射": "Name mappings", "未分类": "Uncategorized",
    "工具头": "Head", "手柄": "Handle", "额外部件": "Extra", "弓臂": "Bow Limb", "箭杆": "Shaft",
    "护甲核心": "Armor Core", "护甲板": "Plates", "镶边": "Trim", "箭羽": "Fletching",
    "弓弦": "Bowstring", "投射物": "Projectile", "本体": "Body", "爆炸核心": "Explosive Core",
    "激光介质": "Laser Medium", "电池": "Battery", "魔法部件": "Magic Part", "力场": "Field",
    "工具": "Tool", "弓": "Bow", "弹射物": "Arrow", "盔甲": "Armor", "通用": "Universal",
    "来源路线": "Source Route", "额外图片": "Extra Image", "额外文本": "Extra Text",
    "状态": "State", "本地存储": "Local Storage", "本地保存失败": "Local save failed",
    "解析与索引": "Parsing & Index", "筛选引擎": "Filter Engine", "通用渲染片段": "Shared Render Helpers",
    "侧栏": "Sidebar", "主渲染": "Main Render", "启动": "Boot", "交互": "Interactions",
    "白名单": "Allowlist", "黑名单": "Denylist", "保存": "Save",
    "已导出": "Exported", "已应用": "Applied", "已删除": "Deleted", "已导入": "Imported",
    "已存在": "already exists", "已清空": "Cleared", "已选": "selected",
    "无": "None", "可合成": "Craftable", "可浇铸": "Castable", "流体": "Fluid",
    "部件": "Parts", "基本信息": "Basic Info", "贴图": "Texture", "数值": "Value",
    "原始": "Raw", "应用": "Apply", "编辑": "Edit", "总览": "Overview", "手册": "Manual",
    "表格": "Table", "来源模组": "Source Mod", "详情": "Details", "返回": "Back",
    "属性": "Properties", "未识别到": "Unrecognized", "数据": "Data", "共": "Total",
    "条": "records", "另有": "another", "方式": "Mode", "合并": "Merge", "按": "by",
    "覆盖": "overwrite", "全选": "All", "全不选": "None", "反选": "Invert",
    "取消": "Cancel", "解析失败": "Parse failed", "无法识别": "Unrecognized",
    "每行一条": "One entry per line", "匹配": "matches", "或名称": "or name",
    "支持": "supports", "通配": "wildcards", "仅保留这些": "(keep only these)",
    "排除这些": "(exclude these)", "物品译名": "Item Names", "格式兼容": "compatibility",
    "导出的材料中": "the dumper exports", "是扁平特性": "traits as a flat trait",
    "数组": "array", "各部件对应关系在": "per-part mapping in", "里": "in",
    "手册内部统一使用": "the manual internally uses", "导入前先归一化": "normalized on import",
    "添加": "Add", "关键词": "Keywords", "名": "Name", "描述": "Description",
    "且": "AND", "或": "OR", "分类": "Category", "结果": "Results", "被": "Referenced",
    "处引用": "times", "处": "times", "排序": "Sort:", "名称": "Name",
    "已使用": "Used", "未使用": "Unused", "绿": "green", "显示": "shown",
    "灰": "gray", "隐藏": "hidden", "耐久": "Durability", "有误": "Invalid",
    "该": "This", "逗号分隔": "comma-separated", "不在": "not in",
    "介于": "Between", "包含": "Contains", "不包含": "Not Contains",
    "删除": "Delete", "导图": "Map", "不是有效的": "Not a valid",
    "中没有": " has no ", "的导图格式": " map format", "同时是": "also the",
    "所选": "Selected", "为": " ", "含": "including", "变体": "variants",
    "色上色": " tint", "时": ", ", "物品": "items", "移除": "Remove",
    "思维": "", "解析": "Parsing", "新": "New", "不": "not ",
    "已更": " updated", "建": "",
})

# longest-key-first replacement over both sides of embedded data
for k in sorted(M, key=len, reverse=True):
    prefix = prefix.replace(k, M[k])
    suffix = suffix.replace(k, M[k])

# fix known artifacts from aggressive short-key replacement
for a, b in [
    ("New ▾", "New ▾"), ("New建 ▾", "New ▾"),
    ("'  not Contains'", "'Not Contains'"),
]:
    prefix = prefix.replace(a, b); suffix = suffix.replace(a, b)

open(DST, "w", encoding="utf-8").write(prefix + m.group(0) + suffix)
left = sorted(set(re.findall(r'[\u4e00-\u9fff]+', prefix + suffix)))
print("wrote:", DST)
print("remaining CJK runs in UI:", len(left))
print("\n".join(left))

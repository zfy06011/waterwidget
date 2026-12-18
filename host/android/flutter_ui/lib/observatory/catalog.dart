// Catalogue and feature grouping from WaterWidget_V34_4_DynamicDock.html.
class StarPlugin {
  const StarPlugin(
    this.id,
    this.name,
    this.family,
    this.subtitle,
    this.quick,
    this.features,
    this.groups,
  );
  final String id, name, family, subtitle;
  final List<String> quick;
  final List<StarFeature> features;
  final Map<String, List<String>> groups;
  StarFeature? feature(String id) =>
      features.where((f) => f.id == id).firstOrNull;
}

class StarFeature {
  const StarFeature(this.id, this.title, this.glyph, this.description);
  final String id, title, glyph, description;
}

const starPlugins = [
  StarPlugin(
    "water",
    "慧生活",
    "WATER / LIFE",
    "取水、设备与钱包",
    ["start", "wallet"],
    [
      StarFeature("start", "立即取水", "water", "选择设备，开始或停止取水"),
      StarFeature("devices", "我的设备", "device", "绑定设备与默认设备"),
      StarFeature("wallet", "钱包与账单", "wallet", "余额、充值与消费流水"),
      StarFeature("tasks", "积分任务", "task", "每日积分任务与记录"),
      StarFeature("account", "账户管理", "user", "登录状态与账号切换"),
    ],
    {
      "用水服务": ["start", "devices"],
      "账户资产": ["wallet", "tasks"],
      "账号与授权": ["account"],
    },
  ),
  StarPlugin(
    "door",
    "一休门锁",
    "DORM / ACCESS",
    "宿舍开门与操作回执",
    ["open", "history"],
    [
      StarFeature("open", "宿舍开门", "door", "门锁状态、绑定与开门回执"),
      StarFeature("history", "最近记录", "history", "操作结果与响应耗时"),
    ],
    {
      "门锁服务": ["open"],
      "操作档案": ["history"],
    },
  ),
  StarPlugin(
    "xiqueer",
    "喜鹊儿",
    "ACADEMIC / ATLAS",
    "课表、教务与学习轨迹",
    ["timetable", "grades"],
    [
      StarFeature("timetable", "我的课表", "scheduleGrid", "周课表与课程详情"),
      StarFeature("grades", "学业成绩", "grade", "学分、均分与绩点"),
      StarFeature("exams", "考试安排", "exam", "考试时间、考场与座位"),
      StarFeature("checkin", "课程签到", "check", "查看签到状态与签到记录"),
      StarFeature("messages", "消息通知", "bell", "调课、停课与教务公告"),
      StarFeature("calendar", "校历", "calendar", "教学周与学期安排"),
      StarFeature("schedule", "作息时间", "clock", "各节次起止时间"),
      StarFeature("classrooms", "空闲教室", "building", "按楼栋、节次查询"),
      StarFeature("level", "等级考试", "diploma", "CET 与等级考试成绩"),
      StarFeature("training", "培养方案", "curriculum", "课程模块与学分进度"),
      StarFeature("account", "账号管理", "user", "学籍信息与登录状态"),
      StarFeature("sync", "数据同步", "sync", "更新本地教务数据"),
    ],
    {
      "日常教学": ["timetable", "checkin", "schedule", "classrooms", "calendar"],
      "学业档案": ["grades", "exams", "level", "training"],
      "教务与账号": ["messages", "sync", "account"],
    },
  ),
  StarPlugin(
    "weilai",
    "蔚来校园",
    "CAMPUS / MACHINA",
    "校园设备、订单与消费",
    ["scan", "orders"],
    [
      StarFeature("scan", "扫码使用", "scan", "扫码或手动输入设备编号"),
      StarFeature("devices", "附近设备", "nearby", "按楼栋与设备类型查找"),
      StarFeature("control", "使用控制", "control", "查看当前使用中的设备"),
      StarFeature("orders", "我的订单", "receipt", "设备使用记录与订单详情"),
      StarFeature("wallet", "校园钱包", "wallet", "余额与消费流水"),
      StarFeature("recharge", "余额充值", "recharge", "选择充值金额并前往支付"),
      StarFeature("stats", "消费统计", "analytics", "按月统计设备消费"),
      StarFeature("favorites", "常用设备", "collection", "查看已收藏的设备"),
      StarFeature("messages", "消息通知", "bell", "服务及订单消息"),
      StarFeature("account", "账号管理", "user", "校园账号与登录状态"),
      StarFeature("support", "客服帮助", "help", "常见问题与服务说明"),
    ],
    {
      "设备星群": ["scan", "devices", "control", "favorites"],
      "消费轨道": ["orders", "wallet", "recharge", "stats"],
      "服务与账号": ["messages", "support", "account"],
    },
  ),
  StarPlugin(
    "daomeng",
    "到梦空间",
    "DREAM / COMET",
    "校园活动与第二课堂",
    ["events", "my"],
    [
      StarFeature("events", "公开活动", "event", "浏览活动、筛选分类与详情"),
      StarFeature("my", "我的活动", "activityCalendar", "已报名活动与参加记录"),
      StarFeature("credits", "学分查询", "credits", "第二课堂学分"),
      StarFeature("messages", "消息通知", "bell", "活动更新与报名消息"),
      StarFeature("profile", "个人信息", "profile", "学校、院系与个人资料"),
      StarFeature("account", "账号核验", "verified", "扫码登录与账号核验"),
    ],
    {
      "活动星群": ["events", "my", "messages"],
      "成长档案": ["credits", "profile"],
      "账号与授权": ["account"],
    },
  ),
];
const shortLabels = {
  "一休门锁": "门锁",
  "蔚来校园": "蔚来",
  "到梦空间": "到梦",
  "立即取水": "取水",
  "我的设备": "设备",
  "钱包与账单": "钱包账单",
  "积分任务": "积分",
  "宿舍开门": "开门",
  "最近记录": "记录",
  "我的课表": "课表",
  "学业成绩": "成绩",
  "考试安排": "考试",
  "课程签到": "签到",
  "消息通知": "消息",
  "公开活动": "活动",
  "我的活动": "我的活动",
  "学分查询": "学分",
  "扫码使用": "扫码",
  "附近设备": "设备",
  "使用控制": "控制",
  "我的订单": "订单",
  "校园钱包": "钱包",
  "余额充值": "充值",
  "消费统计": "统计",
  "常用设备": "常用",
  "账号管理": "账号",
};

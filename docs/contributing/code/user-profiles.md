# 多用户: 哪些每人一份, 哪些整机一份

Android 上一台设备可以有几个用户 (`UserProfileRegistry`, 电视启动时选人)。换用户会重启进程, 所以 `UserProfiles.current` 在一个进程里不变。
iOS 与桌面只有 1 号用户, 下面的规则对它们等于没有。

## 每人一份

| 内容 | 存在哪 |
| --- | --- |
| 收藏、播放记录、搜索记录等 | 自己的库文件 (`UserProfile.databaseFileName`) |
| 登录、个人资料、弹幕屏蔽词、手动查找时选过的资源 | 自己的 DataStore 文件 (`UserProfile.SCOPED_DATASTORE_NAMES`, 文件名 `名字_userN`) |
| 弹幕开关与样式、播放习惯、选源偏好 (`UserSettingKeys`) | 几个用户共用的设置文件里, 键前面加 `userN/` |
| 每部番的选源偏好、改过的搜索名、音轨与字幕 | 几个用户共用的 `preferredAlliances` 文件里, 键前面加 `userN/` |
| 每部番的播放线索与各源的结果 (`SubjectSourceTable`) | 自己的 `subject_sources_userN.json` |
| 与手机同步的账本 (每人一份的那几项) | 自己的 `tv-sync*_userN.json` |

1 号用户的文件名没有后缀、键没有前缀。

## 整机一份

数据源与订阅地址、弹幕服务器、自己添加的分享、网盘登录、缓存、代理与线路、订阅与下载、界面与主题、语言、日志。

播放器与选源设置各是一个对象, 里面有几个字段说的是这台设备 (画质增强、声音直通、隧道播放、刷新率、音量、边播边存; 搜索并发、完整搜索、
验证码识别、搜索缓存时长……), 由 `withDeviceFieldsOf` 列出: 2 号起的用户读的时候这几个字段照 1 号那份, 写的时候写回 1 号那份。
**给这两个对象加字段时要定它归谁**, 归设备的加进 `withDeviceFieldsOf`。

## 读写

- 仓库照常注入 `SettingsRepository` 与 `EpisodePreferencesRepository`, 拿到的就是当前用户的, 不用管前缀。直接拿 `preferredAllianceStore` 的地方要用
  `userSubjectPreferencesStore` (`UserPreferencesStore` 按前缀隔开)。
- 后台的订阅检查不属于哪个用户: 搜索名用 `searchKeywordsOfAllUsers` (每个用户改过的都查), 没有另外定版本要求的照正在用这台设备的人的偏好。
- 删用户 (`deleteUserProfileFiles`) 连他的键与文件一起删。
- 新用户从默认设置开始。

## 升级

设置整机一份的版本升级上来时, 每个已有的用户各得一份当时的设置 (`UserSettingsSplit`, 在应用入口里、打开设置之前做一次; 做没做过记在
`UserProfilesSave.settingsSplit`)。

## 设置页

每一类设置在清单里写明归谁 (`TvSettingsScope`), 设备上有几个用户时写在这一类最上面; 每人一份的类里共用的项用 `sharedByUsers { }` 包起来, 说明里会多一句。
控制台的「设置」同样在每组标题下面写一句。

## 换电视与同步

- 换电视 (`domain/devicemigration`): 每个用户带着自己的设置过去 (`DeviceMigrationProfile.preferences` / `subjectPreferences`); 旧电视是设置整机一份的版本时,
  每个用户都得到那一份。新电视上原有用户的设置不动。
- [手机与电视同步](tv-sync.md): 每人一份的几项各记各的账; 整机一份的 (数据源、网盘登录) 只跟最先开启同步的那个用户。

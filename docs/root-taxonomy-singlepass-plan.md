# 根系圖式「單向不互擾分類管線 × 3,000+ 全場景涵蓋 × 專案隔離」計畫書

> [!NOTE]
> 本計畫書專門解答「**為什麼以前準、最近反而又亂掉**」的根本原因，並提出一套 **「單向流水線 ＋ 根系樹狀正交分類（Orthogonal Root-Tree Taxonomy） ＋ 嚴格專案隔離」** 架構。**目前僅完成深度規劃，尚未修改任何專案程式碼。**

---

## 一、深度診斷：為什麼以前很準，最近反而又亂掉？

核心原因並不是模型變笨，而是 **「補丁疊補丁、多個地方同時有權改寫主分類、且不同專案混在同一個草稿」**：

1. **多頭馬車互相打架（同一欄位被改 4 次）**：
   - 目前的 `subjectType` 與 `personRole` 會依序被 `ML Kit` → `MobileCLIP2 (>=0.68 強壓覆蓋)` → `Stage 4 補救` → `clusterScenes 後段跨鏡共識` 輪流改寫。每次為了解決 A 問題（例如鴨川跳石補救），調了第 2 層或第 4 層，就順手把前面原本正確的 `PEOPLE_INTERACTION`／`ARCHITECTURE_LANDMARK` 蓋掉。
2. **「主體（名詞）」與「情境／動作／天氣／品質（形容詞）」塞進同一個框裡互搶**：
   - 像「主角在咖啡廳吃拉麵、外面下雨」這顆鏡頭，本來同時有 `主角`（人）、`咖啡廳/拉麵`（地與物）、`雨天`（氣候）。舊架構沒有分層，讓它們在同一個 10 類 `SubjectType` 裡搶唯一一個位子，今天贏的是人、明天贏的是店、後天又被 CLIP 猜的字蓋成別的。
3. **跨專案混檔汙染**：
   - 當您在沒有建立／切換新草稿時匯入第 2 批影片（預設附加模式 `replaceExisting = false`），`202501xx` 大阪京都與 `202602xx` 第 2 批全部被寫進同一份 `我的旅遊影片2`（Day 1～7），造成跨年度的人臉聚類、地區鎖定與相對評分池互相汙染。

---

## 二、根系圖式分類架構：用「5 條獨立主根系 × 多維正交標籤」涵蓋 3,000+ 場景

> [!IMPORTANT]
> **不互相干擾的核心鐵律：**
> 把「人、事、物、地、景、氣候、光影、運鏡、聲音、畫質」**拆成彼此正交（互不覆蓋）的 5 大根系樹**！每個鏡頭在每個根系樹底下各自長出精確分支，**絕對不讓「天氣」或「背景地點」把「主角是誰」蓋掉，也不讓「人物出現」把「神社/美食」抹除！**

```
                       【單一鏡頭 100% 全幀鑑識實體（唯讀物理層）】
                                       │
         ┌──────────────┬──────────────┼──────────────┬──────────────┐
         ▼              ▼              ▼              ▼              ▼
   [主根系 1]     [主根系 2]     [主根系 3]     [主根系 4]     [主根系 5]
   誰是保護主角    在做什麼事/物   身處什麼地景    光影氣候氛圍    構圖與音畫紅線
  (Subject Root) (Action/Object)(Scene/Place) (Env/Weather)  (Quality/Gate)
```

以下列出 **5 大主根系 → 次根系 → 細分鬚根（共可交叉組合出 3,000+ 種精確旅拍情境）**：

### 主根系 1：人物與生物主體（Who / Protected Entity）— 由物理證據鎖定，CLIP 禁止篡改
- **1A. 主角群（`PROTAGONIST`）**：全片 `Cast List` 臉孔指紋 ＋ 當日衣物色塊背影吻合
  - 鬚根：`單人自拍` / `雙人甜蜜合照` / `多人團體合影 (>=3人)` / `主角背影前行` / `回眸看鏡頭`
- **1B. 旅伴／街拍人物（`SUPPORTING` / `STREET_HUMAN`）**：畫面核心區有清晰人體或臉（非路人誤入）
  - 鬚根：`旅伴互動` / `職人/店員手部服務` / `表演者/舞者` / `街拍剪影行人`
- **1C. 動物萌寵（`ANIMAL_HERO`）**
  - 鬚根：`鹿/奈良公園` / `貓咪/咖啡館寵物` / `犬隻` / `鳥類/海鷗` / `水族館海洋生物` / `動物園野生動物`
- **1D. 無主角純物／純景（`NON_HUMAN`）**：當 `faceAreaRatio < 0.02` 且無前景人物骨架時**強制鎖死此分支**（徹底根絕空景變成 `PEOPLE_INTERACTION`）

### 主根系 2：事件、動作與手持核心物（What / Activity & Object）— 獨立於背景之外
- **2A. 餐飲美食（`FOOD_DINING`）**
  - 鬚根：`熱湯拉麵/烏龍` / `壽司/生魚片/海鮮丼` / `燒肉/烤串/鐵板` / `甜點/蛋糕/冰淇淋` / `手搖飲/咖啡拉花` / `街邊小吃/夜市攤` / `乾杯舉杯` / `筷子夾起特寫`
- **2B. 文化體驗與儀式（`CULTURE_EVENT`）**
  - 鬚根：`神社參拜/搖鈴/繪馬` / `抽籤/御守/達摩` / `祭典遊行/表演` / `和服/民俗體驗` / `手作體驗/陶藝`
- **2C. 購物與開箱（`SHOP_CRAFT`）**
  - 鬚根：`文創小物/伴手禮展示` / `市集攤位瀏覽` / `商品貨架挑選` / `開箱拆封`
- **2D. 交通載具與動態過場（`TRANSIT_VEHICLE`）**
  - 鬚根：`電車/新幹線外觀駛過` / `車廂內窗景移動` / `汽車/自駕視角` / `渡輪/觀光船` / `纜車/摩天輪俯瞰` / `機場/登機` / `街道行走/斑馬線`
- **2E. 第一人稱 POV 手物動作（`POV_HAND`）**
  - 鬚根：`手拿車票/護照` / `手持飲料打卡` / `觸摸/撫摸動物` / `遞物/接物`

### 主根系 3：地點、地標與自然地景（Where / Place & Setting）— 允許跟主根系 1/2 並存
- **3A. 歷史古蹟與宗教建築**
  - 鬚根：`朱紅鳥居/參道` / `日式古寺/木造屋簷` / `天守閣/城堡` / `歐式教堂/廣場` / `石燈籠/庭園枯山水`
- **3B. 現代城市與商業空間**
  - 鬚根：`商店街/拱廊` / `高空展望台/塔景` / `霓虹十字路口/都會街道` / `咖啡館內裝` / `居酒屋/餐館` / `傳統魚市場/夜市` / `飯店大廳/旅宿房間` / `車站月台`
- **3C. 山岳、森林與季節植物**
  - 鬚根：`富士山/雪山遠景` / `櫻花花海` / `楓葉/銀杏` / `竹林步道` / `高山草原/步道`
- **3D. 水域與海岸**
  - 鬚根：`河川/鴨川跳石` / `湖泊倒影` / `沙灘/海浪` / `瀑布/溪流` / `港口/碼頭`

### 主根系 4：光影、氣候與時間脈絡（When & Weather）— 物理數據＋拍攝時刻聯合鎖定
- **4A. 光影時段**（結合 `captureHourOfDay` + 亮度 + 色溫）
  - `晴朗日光 (DAYLIGHT)` / `黃金日出日落 (GOLDEN_HOUR：僅限清晨5-8或傍晚16-18)` / `魔幻藍調 (BLUE_HOUR)` / `城市霓虹夜景 (NIGHT：18點後或低亮高對比)` / `暖黃室內光 (INDOOR_WARM)`
- **4B. 氣候與空氣感**
  - `清透晴天 (CLEAR)` / `陰雨濕地反光 (RAIN_OVERCAST：需同時低對比＋低飽和＋非晴天強反光)` / `飄雪雪景 (SNOW_HIGH_KEY)` / `霧氣山嵐/熱湯蒸氣 (MIST_STEAM)`

### 主根系 5：攝影師意圖、運鏡、聲音與紅線閘門（How & Quality Gate）— 決定「能不能用、放哪一幕、裁幾秒」
- **5A. 拍攝意圖**：`空間建立 (ESTABLISH)` / `登場揭幕 (REVEAL)` / `跟拍追隨 (FOLLOW)` / `焦點展示 (SHOWCASE)` / `情感互動 (BONDING)` / `移動過場 (TRANSIT)`
- **5B. 表情與神態（僅有前景人臉時計算）**：`😄大笑` / `😊微笑` / `😮驚喜` / `🙂自然` / `⚠️低頭滑手機` / `⚠️閉眼眨眼尷尬`
- **5C. 音畫價值**：`真實對話/笑聲 (VOCAL_HERO)` / `高質感ASMR (水聲/鐘聲/電車/烹飪)` / `純淨可用 (CLEAN)` / `環境噪聲/風切 (MUTE_NOISE)`
- **5D. 修剪後物理紅線閘門（Post-Trim Gate）**
  - **先做邊緣切頭＆抬手瞄準期修剪 → 再針對「保留下來的安全窗」重算比例**：
    - `CLEAN_SAFE`（乾淨居中或輕微 `<25%` 貼邊已避開）
    - `MINOR_CROP_PEN`（中度 `25%–39%` 切邊：扣分並鎖最高 `C 尚可`）
    - `HARD_REJECT (⛔ X不可用)`（修剪後仍 `headCut >= 40%` 或 `faceCrop >= 40%` 或 `halfFaceCut >= 25%` 或 `死白過曝 >= 55%` 或 `攝影指導致命負評確認`）

> **組合威力範例（零衝突）**：  
> 一支「主角夜晚在大阪商店街手拿熱騰騰章魚燒笑看鏡頭」的影片，不再為了搶唯一分類而互打，而是精確長成：  
> **`[主根1: PROTAGONIST 單人微笑]` ＋ `[主根2: FOOD_DINING 街邊小吃 + POV_HAND]` ＋ `[主根3: 商店街拱廊]` ＋ `[主根4: NIGHT 霓虹夜景]` ＋ `[主根5: BONDING · CLEAN_SAFE]`**  
> 同時所有衍生標籤（黃/藍/綠/紅標、12動態子類、`S/A/B/C/T/X` 分級）**只能單向讀取這 5 大根系結果，絕不回頭偷改主體**！

---

## 三、單向不互擾執行管線（6 階段嚴格單向流）

```
[Stage 1] 硬體全幀掃描 ＋ 壞檔預濾 (<32KB) ＋ 720p雙幀OCR（精簡過濾亂碼）
    │
[Stage 2] 全片共識（僅鎖定「地區代碼」與「主角群 Cast List + 衣物指紋」，不改任何主體標籤）
    │
[Stage 3] 0.25s 512px 全幀 ML Kit ＋ 0.10s 全主體邊界框共幀微檢 ＋ 抬手瞄準期＆切頭自動修剪
    │     ▼ （先修剪！）
[Stage 4] 【Post-Trim 物理紅線終審】→ 修乾淨的片段直接解鎖 SAFE，修不乾淨的直打 X_REJECT；
    │                                  同時計算唯一【5大主根系分類】（權限凍結，後續不可再改！）
[Stage 5] 漏網補撈（與既有切片強制保持 >=0.5s 間距，0% 重疊保證）
    │
[Stage 6] 【單向衍生層】→ 依「已凍結的 5 大根系」單向算出 ColorTag / SubCluster / S~X 分級 / 9:16跨距檢查
```

---

## 四、嚴格「專案隔離（Project Isolation）」設計

徹底解決您遇到「第 2 個專案資料夾匯入後跟第 1 個變成同一個」與「跨批互相汙染」的問題：

1. **匯入防呆分流彈窗（Smart Batch Isolation Guard）**：
   - 當目前草稿已經有影片時，若使用者點擊「＋ 匯入旅遊影片」，系統在進入 Stage 1 前先比對新影片與現有草稿的 **拍攝日期差距（`> 2 天`）或相簿來源資料夾**。
   - 只要偵測到「這是一批新旅程／新任務」，立刻彈出清楚選項：**「🆕 建立獨立新專案並匯入（推薦）」** vs 「➕ 併入目前專案」。
2. **分析任務 `draftId` 不可變鎖定（Async Task Draft Binding）**：
   - `runSixStageVideoReview` 啟動當下立刻鎖定目標 `targetDraftId`；即使分析中途使用者切換或新建草稿，分析完成寫回草稿時也只會寫入當時鎖定的 `targetDraftId`，絕不覆寫別的專案。
3. **快取命名空間隔離 + 一鍵清快取獨立化**：
   - 共用磁碟的單支影片物理特徵快取（`stage1_*.json` / `video_*.json`）與「跨影片人臉聚類／章節／草稿選片清單」完全分層；載入舊快取時必須檢查架構版本號（`schemaVersion >= 191`），舊版污染快取不會直接混用。
4. **獨立的「專案切換膠囊與清空按鈕」**：
   - 在匯入頁最上方明確顯示目前正在編輯的草稿名稱與影片日期範圍（例如 `專案2（2026/02 · 65支）`），一眼確認不會傳錯專案。

---

### 下一步確認
請您檢視這份「**根系圖式 5 大正交分類（3,000+ 組合）＋ 單向不互擾管線 ＋ 專案隔離**」計畫書：
- 確認架構與分類細度符合您的期待後，只要告訴我「**開始執行**」，我就會依照這份計畫書一次將舊的多頭覆蓋邏輯全部清除，改寫為乾淨穩定的單向管線並編譯新版讓您實測！

---

## 五、深度深化（回應問題一）：複雜交錯情境的「主次分權配對」實戰拆解

您舉的這個情境非常經典，也是最容易讓一般 AI 當場錯亂的「多元素同時搶焦點」畫面：
> **情境**：*男主角與伴侶（雙人互動：男笑、女伴生氣打鬧）＋ 陰天微陽光帶毛毛雨 ＋ 行走在斑馬線旁 ＋ 路人牽小狗 ＋ 汽車穿越*

在舊架構里，這個片段會因為汽車經過、小狗出現、斑馬線條紋而一直跳來跳去（一會兒變交通、一會兒變寵物、一會兒變過場）。但在**深化版 5 大主根系＋「焦點權重分層（Hero / Context / Intruder）」**下，我們這樣精準配對：

### 1. 五大根系如何各自精確紀錄（不搶位、不漏接）
| 根系 | 系統讀取到的物理＆語意事實 | 判斷機制與防搶奪規則 | 最終輸出分支 |
|---|---|---|---|
| **主根 1｜誰是保護主角** | 2 張前景人臉（佔比 `>= 4%`）且比對 `Cast List` 吻合、駐留 `>= 70%` 幀；路人牽狗與汽車僅出現在邊緣／背景且駐留短暫（`< 35%`） | **物理駐留＋前景深度鎖定**：前景雙主角勝出；小狗／路人被降標為 **次要背景彩蛋（`ambientActors: [DOG, PASSERBY]`）**，絕不覆蓋主體！ | `PROTAGONIST_COUPLE`（雙人主角互動） |
| **主根 2｜在做什麼事／動作** | `smileProb >= 0.45`（男笑）＋ 兩人肢體接近／揮手動態高（`Pose/Hand` 互動）＋ `laughter/speech` 音訊 | **主體框內動作解析**：判定為「情侶逗趣打鬧互動」；旁側穿越的汽車只在背景，**不觸發 `TRANSIT_VEHICLE` 主體**。 | `PLAYFUL_INTERACTION`（打鬧笑聲互動） |
| **主根 3｜身處什麼地景** | 斑馬線幾何條紋＋建築街道＋微弱車流標籤 | 地景層專門負責環境定位，保留「城市斑馬線街景」，**不與主角打架**。 | `CITY_CROSSWALK_STREET`（都市街頭斑馬線） |
| **主根 4｜光影氣候** | `saturation` 偏低（`0.16–0.22`）但局部高光亮斑存在（雲層透出一絲陽光）＋ 濕地反光紋理 | **新增「複合微氣候（`OVERCAST_SUNBREAK` 雲隙微光）」**：用全域低飽和＋局部高光標準差區分「死氣陰雨」與「有光影層次的微雨」，保留清新電影感，不會誤判成暗沉陰天廢片。 | `DAYLIGHT_OVERCAST_SUNBREAK`（陰天微光微雨） |
| **主根 5｜意圖、音畫與紅線** | 邊走邊聊、雙人表情鮮活無眨眼、沒有半臉截斷；車經過只佔單側非核心區；音訊有真實笑聲對話 | 雖然是「走路」且「斑馬線」，但因主根 1 是「雙人打鬧笑臉」＋主根 5 有笑聲，**禁止被 `isTransitBroll` 降為過場廢片！** 反而升為高情感 **`BONDING_HIGHLIGHT`**。 | `INTENT=BONDING` · `VOCAL_HERO(保留笑聲)` · `CLEAN_SAFE` |

### 2. 「主體層級 × 情境標籤」的通用配對擴展規則（適用 3,000+ 組合）
為了讓單向管線能靈活配對出各種複合場景而不僵化，建立以下 **3 條複合配對律**：
1. **「前景互動豁免過場律」**：只要 `主根1 = 主角群` 且有明確情感互動（笑臉／對話／打鬧／牽手），即使 `主根3 = 斑馬線 / 車站 / 走廊`，**一律享有過場豁免權**，不可被當成 `1.5s` 普通過場一刀切掉。
2. **「多主角表情雙軌容錯律」**：雙人合照中常見「一個大笑、一個嘟嘴／假裝生氣打鬧」，不能用單人標準把「生氣誇張臉」誤殺為 `isAwkwardExpr`（尷尬臉）——只要同框另一人為笑容或互動動態正常，即認定為 **戲劇張力互動（`PLAYFUL_BONDING`）** 給予加分！
3. **「背景事件副標保留律」**：畫面沒搶走主體的「經過汽車、路人小狗、飄落櫻花」不丟棄，而是存進 `contextTags`（如 `情境補充：街頭遇見小狗與車流`），供剪輯大腦做色彩／文案與蒙太奇聯想。

---

## 六、深度深化（回應問題二）：5 大根系如何實際驅動剪輯大腦？

分類做完後，**剪輯大腦（`ChapterStoryPlanner` + `EditorBrain` + `BeatCutPlannerV7`）必須真正「讀懂並執行」這 5 條根系**，而不是最後又只看 `highlightScore` 亂排。以下說明在 **「敘事模式 × 人物佔比」** 不同組合下的具體運作邏輯：

### 1. 兩大敘事模式 × 5 大根系的實質差異
| 維度 | `0 嚴格順敘`（紀錄旅遊時光軸） | `100 神畫面／高光優先`（電影感 / Reels 爆款） |
|---|---|---|
| **時間順序規則** | 嚴格鎖死 `Day -> 章節 -> 拍攝時間` 單調遞增，**同景點內連同「男笑女鬧」也必須按事件發生順序播放**。 | **完全打破時間限制**！只依「音樂 4 幕能量曲線（開場鉤子 → 探索鋪陳 → 副歌大高潮 → 沉澱收尾）」重組全片。 |
| **如何挑出剛才那顆「情侶斑馬線打鬧」？** | 在該天該站（例如 Day 2 第 4 站）**必入選為該站的「情感核心鏡（A-Roll Anchor）」**；前後會配一顆同一站的「街景建立」或「交通轉場」交代我們走在這條街上。 | 直接把這顆的 **`主根5 (BONDING + 笑聲 + 陰天微光)`** 拿去跟全片競爭，因為情緒張力極高，極大機率被吸進 **Act 3 副歌爆發區**，並配一首有節奏感的畫面切入點，讓笑聲與鼓點吻合！ |
| **轉場與呼吸配法** | 同站內用乾淨 `hard_cut`，只有在換站／換日／`主根4` 從晴轉夜時才給 `cross_dissolve`。 | 允許 **跨時空蒙太奇（Match-Cut）**——例如用 `主根2/5` 的同向動態（左移接左移、笑聲接高潮鼓點），靠 `blend_whip / zoom` 串起不同天的神畫面。 |

### 2. 「各種人物佔比（0% ～ 100%）」如何與根系聯動調度？
因為現在有 **「主根 1（保護主角）」與「主根 3（地景空間）」雙軌分離**，不同人物佔比不會再抓不到素材或誤抓空景：

- **純風景／景點取向（人物 `0% – 20%`）**：
  - 選片池嚴格過濾，優先提取 **`主根1 = NON_HUMAN`＋`主根3 = 地標/山海/水域`** 的高穩定度建立鏡，**連 `0.00` 人臉的鴨川背影也不會混進人物配額**；
  - 僅有的 `10–20%` 人物名額會留給全片情緒分數最高（例如上述**笑臉打鬧或燦爛笑容**）的 `1–2` 顆作為整支片的畫龍點睛。
- **均衡旅遊 Vlog（人物 `30% – 60%`）**：
  - 嚴格以 **時間加權（Time-Weighted Seconds）** 追蹤人臉與純景秒數，在每個章節強制實行 **「主根3（建立地景 B-Roll）→ 主根1（主角互動體驗 A-Roll）→ 主根2（美食/POV細節）」** 的節奏呼吸交替。
  - 當某一段 `主根5` 標記為 `VOCAL_HERO`（有清晰笑聲對話），**時間分配器會主動給它 `2.6s–3.6s` 保留完整笑聲與微光氛圍**，不會為了湊人物比例硬塞一顆 `1.2s` 閃切。
- **人物互動／情侶聚會取向（人物 `70% – 100%`）**：
  - 大幅拉高 **`主根1 (PROTAGONIST_COUPLE / GROUP_HERO)`** 與 **`主根2 (PLAYFUL_INTERACTION)`** 的選取與秒數權重；
  - 並且 **解除對非人物過場的硬性插入要求**：即使連著幾顆都是主角互動，只要在 **`主根3`（街景 vs 神社 vs 咖啡廳）** 或 **`主根5`（景別：特寫 ↔ 中景、光影：晴天 ↔ 微雨微光）** 有變化，就允許人物與人物直接順暢接續（不再無腦硬插空景打斷兩人打鬧的情緒連貫性）！

---

### 下一步確認
這兩份計畫（[root-taxonomy-singlepass-plan.md](file:///C:/Users/admin/.gemini/antigravity/brain/1e1d9bfc-1508-4023-b054-dc5c66b6a7ad/root-taxonomy-singlepass-plan.md) 的全篇 1–6 章）已經把：
1. **單向不互擾 5 大根系分類（涵蓋複雜情境與 3,000+ 組合）**
2. **剪輯大腦如何按「嚴格順敘 / 神畫面 × 0%–100% 人物佔比」精準調度**
3. **專案隔離防混檔**

全部深化定案。您審閱過如果沒問題，請告訴我「**開始執行**」，我就會把這套架構分步實作進程式並重新測試驗證！

---

## 七、進階細緻化：5 大主根系全面擴編至「每根系 12 條以上次分支」（合計 60+ 次分支）

> [!TIP]
> **為什麼細分到每根系 12 條以上反而更準、而且不會變慢？**
> 因為這 60+ 條次分支使用的都是 **同一批已經算好的物理與語意信號**（ML Kit 400 標籤、人臉／手部／骨架座標、物件框、MobileCLIP2 概念庫、色溫亮度、音訊與拍攝時刻），只是把「大雜燴桶」拆成 **60 個彼此正交的精準抽屜**，讓每顆鏡頭既不會漏掉細節，也方便剪輯大腦做極精細的配比與蒙太奇串接！

### 主根系 1｜保護主角與生物主體（12 條次分支）
1. `PROTAGONIST_SOLO`：主角單人特寫／自拍
2. `PROTAGONIST_COUPLE`：情侶／雙人主角甜蜜互動
3. `PROTAGONIST_GROUP`：多人好友／家庭合影（`>= 3` 人前景臉）
4. `PROTAGONIST_BACK_TRACK`：主角背影前行（臉轉過去但衣物指紋吻合）
5. `COMPANION_CANDID`：側拍旅伴自然神態／回眸
6. `STREET_HUMAN_HERO`：街拍行人／異國旅人（無主角臉但人體佔前景核心）
7. `ARTISAN_PERFORMER`：職人料理手部／街頭藝人／祭典舞者
8. `ANIMAL_DOMESTIC`：貓咪／狗狗等親切寵物（含與人互動）
9. `ANIMAL_WILD_ZOO`：奈良小鹿／海鷗／水族館／動物園生物
10. `CROWD_ATMOSPHERE`：慶典人潮／車站人流氛圍（群體為主體）
11. `SILHOUETTE_HUMAN`：逆光剪影人物（藝術輪廓，不檢人臉五官）
12. `NON_HUMAN_PURE`：純景純物無生物（嚴格鎖死，不准任何人物標籤滲入）

### 主根系 2｜事件、動作與核心物件（14 條次分支）
1. `FOOD_HOT_MEAL`：熱湯拉麵／鍋物／定食／丼飯
2. `FOOD_SUSHI_RAW`：壽司／生魚片／海鮮料理
3. `FOOD_GRILL_STREET`：燒肉／串燒／章魚燒／夜市小吃
4. `FOOD_SWEET_DRINK`：甜點蛋糕／抹茶冰淇淋／手搖飲／拉花咖啡
5. `FOOD_TOAST_CHEERS`：舉杯乾杯／碰杯儀式
6. `POV_HAND_HOLD`：第一人稱手拿美食／飲品／車票／御守特寫
7. `WORSHIP_RITUAL`：神社參拜／合掌／搖鈴／抽籤／寫繪馬
8. `SHOP_CRAFT_UNBOX`：選物店逛街／達摩擺飾／伴手禮開箱
9. `VEHICLE_EXTERIOR`：電車／新幹線／汽車／船隻外觀行進過鏡
10. `VEHICLE_INTERIOR_RIDE`：搭乘電車／纜車／摩天輪／車內窗景
11. `WALKING_EXPLORE`：旅人漫步探索／逛街／爬階梯／過馬路
12. `PLAYFUL_INTERACTION`：情侶朋友嬉鬧／打鬧／逗趣肢體互動
13. `SPORTS_ADVENTURE`：滑雪／衝浪／單車／奔跑跳躍高動態
14. `REST_RELAX_STAY`：飯店開箱／泡湯／窗邊放空／閱讀歇息

### 主根系 3｜地點、地標與自然地景（14 條次分支）
1. `SHRINE_TORII_TEMPLE`：朱紅鳥居／神社參道／木造古寺
2. `CASTLE_HERITAGE`：天守閣／城堡／歐式教堂／歷史古蹟
3. `URBAN_LANDMARK_TOWER`：展望台／高塔／摩天大樓／地標廣場
4. `SHOPPING_ARCADE`：商店街拱廊／地下街／百貨櫥窗
5. `LOCAL_MARKET_ALLEY`：傳統魚市場／夜市／老街石板巷弄町家
6. `CAFE_DINING_INTERIOR`：咖啡館內裝／居酒屋／質感餐館環境
7. `STATION_PLATFORM_AIRPORT`：火車站月台／地下鐵站內／機場大廳
8. `CROSSWALK_CITY_ROAD`：都市十字路口／斑馬線／高架橋車流
9. `MOUNTAIN_SNOW_PEAK`：富士山／雪山稜線／高山大景
10. `FOREST_BAMBOO_TRAIL`：竹林小徑／森林步道／杉木參道
11. `SEASONAL_FLORA`：櫻花／楓紅／銀杏／花海近景與隧道
12. `RIVER_LAKE_REFLECTION`：河川／鴨川跳石／湖泊水面倒影
13. `OCEAN_BEACH_COAST`：沙灘／海浪／斷崖海岸／港灣碼頭
14. `HOTEL_INDOOR_STAY`：旅宿房間／溫泉旅館／博物館展廳

### 主根系 4｜光影、氣候與時間脈絡（12 條次分支）
1. `CLEAR_CRISP_DAY`：晴朗高通透日光
2. `BACKLIT_AIRY_DAY`：逆光微透日系空氣感（非過曝死白）
3. `GOLDEN_SUNSET_WARM`：真清晨／傍晚黃金暖陽（5–8h / 16–18h）
4. `BLUE_HOUR_DUSK`：日落後魔幻藍調暮色
5. `NEON_NIGHT_VIVID`：都會霓虹燈火夜景
6. `QUIET_LOWLIGHT_NIGHT`：靜謐夜巷／暗部柔和微光夜拍
7. `INDOOR_WARM_TUNGSTEN`：暖黃燈泡室內／咖啡廳溫馨光
8. `INDOOR_COOL_NEUTRAL`：商場／美術館／車站冷白室內光
9. `OVERCAST_SUNBREAK`：陰天微透陽光（雲隙光／微雨清新調）
10. `RAIN_WET_REFLECTION`：明確陰雨／濕地積水倒影
11. `SNOW_HIGH_KEY_BRIGHT`：純白雪地高明度反光
12. `MIST_STEAM_HAZE`：山嵐薄霧／溫泉白煙／熱食蒸氣感

### 主根系 5｜攝影師意圖、表情、運鏡、音畫與紅線（13 條次分支）
1. `INTENT_HOOK_OPENING`：高張力動態或絕美大景開場鉤子
2. `INTENT_ESTABLISH_VISTA`：廣角穩定定格／緩搖交代空間
3. `INTENT_REVEAL_PUSH`：推進／轉出／遮擋揭開的登場鏡頭
4. `INTENT_FOLLOW_TRACK`：跟拍移動中人物／車輛／動物的流暢軌跡
5. `INTENT_ORBIT_HERO`：環繞主體運鏡（背景轉、中心主體穩）
6. `INTENT_SHOWCASE_HOLD`：刻意停穩展示食物／小物 `>= 1.5s`
7. `INTENT_BONDING_VIBE`：雙人／多人互動與情感交流核心
8. `INTENT_TRANSIT_BRIDGE`：純移動過場橋樑（嚴控 `1.4–2.1s`）
9. `EXPR_JOY_LAUGH_SMILE`：開懷大笑／真誠微笑（加冕 S 級核心候選）
10. `EXPR_PLAYFUL_SURPRISE`：驚喜張嘴／雙人互動中生氣打鬧張力表情
11. `EXPR_NEGATIVE_PHONE_BLINK`：低頭滑手機／發呆／單人閉眼歪嘴（扣分降級）
12. `AUDIO_VOCAL_OR_ASMR`：真實笑聲對話（保留原音＋閃避）或高質感 ASMR（列車/水聲/鐘聲微幅保留 `20%`）
13. `GATE_REJECT_REDLINE`：修剪後仍半臉／嚴重切頭（`>= 40%`）／死白過曝（`>= 55%`）／致命負評（直打 `⛔ X不可用`）

---

### 對齊總結：65 條正交次分支帶來的實戰好處
- **精準度大幅提升**：每顆鏡頭會同時得到 5 條清楚的標籤（例如 `PROTAGONIST_COUPLE` + `PLAYFUL_INTERACTION` + `CROSSWALK_CITY_ROAD` + `OVERCAST_SUNBREAK` + `INTENT_BONDING_VIBE`），彼此絕不覆蓋。
- **剪輯大腦「防視覺重複」進化為「5 維不重複」**：就算同樣是人物，連續兩顆也可以做到「上一顆在神社微笑、下一顆在斑馬線打鬧」、「上一顆是跟拍車、下一顆是舉杯特寫」，讓 `100%` 滿血素材庫調度出真正電影級的豐富度！

---

## 八、全球化去偏見升級：擴編至「全球全地形／全文化」通用根系架構（只規劃・未執行）

您點出了非常關鍵的盲點：**目前的分類與標籤（鳥居、抹茶、達摩、鴨川、天守閣）過度以日本旅遊為核心**；一旦這套 App 拿去剪歐洲（教堂、古堡、雪山、咖啡座）、東南亞（海島、夜市、嘟嘟車、寺廟）、美加澳洲（公路自駕、峽谷、都市天際線、國家公園）或台灣本地旅遊，就會因為標籤對不上而出現誤判或只能塞進「其他」。

以下將原本偏日系的次分支全面重整為 **「全球通用語意骨幹（Global Canonical Branches）」＋「可選地區文化子標籤（Optional Regional Flavor）」**：平時以全球通用的根系運作，只有真實辨識到地區語言/地標時才加上文化細註（例如 `歐洲教堂`、`泰國水上市場`、`日本神社`、`澳洲海岸公路`）。

---

### 主根系 1｜全球人物與生物主體（12 條全球通用分支）
1. `PROTAGONIST_SOLO`：主角單人自拍／獨旅肖像
2. `PROTAGONIST_COUPLE`：雙人主角／情侶甜蜜互動
3. `PROTAGONIST_GROUP`：多人親友／團隊大合照（`>= 3` 人前景臉）
4. `PROTAGONIST_BACK_TRACK`：主角背影前行（衣物與身形連貫吻合）
5. `COMPANION_CANDID`：旅伴自然側拍／回眸互動
6. `STREET_HUMAN_HERO`：異國街拍行人／當地居民（前景核心主體）
7. `ARTISAN_PERFORMER`：街頭藝人／樂手／廚師料理／舞者演出
8. `ANIMAL_COMPANION`：都市貓咪／犬隻／咖啡館或街頭親切寵物
9. `ANIMAL_WILD_SAFARI`：野生動物／草原／國家公園／鹿／羊駝／袋鼠／鳥類
10. `ANIMAL_MARINE_AQUATIC`：海洋生物／水族館／珊瑚魚群／海豚海龜／潛水同框
11. `CROWD_FESTIVAL`：嘉年華／演唱會／市集／車站人潮氛圍
12. `NON_HUMAN_PURE`：純景純物無生物（嚴格鎖死，不准任何人物標籤滲入）

### 主根系 2｜全球活動、美食、交通與動態（16 條全球通用分支）
1. `FOOD_WARM_BOWL_SOUP`：全球熱食／湯麵／燉菜／燉飯／咖哩／火鍋
2. `FOOD_GRILL_STEAK_BBQ`：牛排／燒烤／串燒／鐵板料理／地中海烤肉
3. `FOOD_SEAFOOD_FRESH`：海鮮拼盤／生魚片壽司／龍蝦／港式或地中海海味
4. `FOOD_BAKERY_PASTA_CAFE`：早午餐／可頌麵包／義大利麵／披薩／輕食拼盤
5. `FOOD_STREET_SNACK_MARKET`：全球街頭小吃／夜市／塔可／可麗餅／小吃攤
6. `FOOD_DESSERT_BEVERAGE`：甜點／義式冰淇淋／蛋糕／手沖咖啡／特色飲品
7. `DRINK_TOAST_NIGHTLIFE`：乾杯舉杯／精釀啤酒／葡萄酒／酒吧微醺時刻
8. `POV_HAND_OBJECT`：第一人稱手拿登機證、門票、地圖、飲品或紀念品展示
9. `CULTURE_HERITAGE_RITUAL`：各國宗教／祈福／點蠟燭／許願池／傳統儀式體驗
10. `MUSEUM_ART_CRAFT`：美術館看展／手作工坊／市集選物／伴手禮開箱
11. `TRANSIT_RAIL_TRAM`：高鐵／復古路面電車／地鐵／火車外觀過鏡或窗景
12. `TRANSIT_ROAD_SCENIC`：公路自駕／敞篷車／巴士／單車／嘟嘟車／露營車
13. `TRANSIT_AIR_SEA_CABLE`：飛機起降窗景／郵輪渡輪／貢多拉／高山纜車／熱氣球
14. `PLAYFUL_INTERACTION`：嬉鬧、牽手奔跑、擁抱、逗趣打鬧互動
15. `OUTDOOR_ADVENTURE`：登山健行／滑雪／衝浪／潛水／獨木舟／極限運動
16. `STAY_WELLNESS_CHILL`：飯店開箱／海島躺椅／溫泉泳池／窗邊放空歇息

### 主根系 3｜全球地景、建築與自然地形（16 條全球通用分支）
1. `RELIGIOUS_SACRED_SITE`：大教堂／清真寺／佛寺／神社／古老修道院
2. `HISTORIC_CASTLE_RUINS`：歐式城堡／宮殿／古城牆／古代遺跡／皇宮
3. `OLD_TOWN_COBBLESTONE`：石板路老街／歐洲小鎮／歷史巷弄／傳統民居
4. `MODERN_SKYLINE_TOWER`：摩天大樓／高空觀景台／鐵塔／跨海大橋／地標廣場
5. `NEON_NIGHT_DISTRICT`：繁華夜景街區／時代廣場級霓虹／夜生活大道
6. `LOCAL_MARKET_ARCADE`：室內市場／商店街拱廊／傳統市集／夜市攤棚
7. `DINING_CAFE_AMBIENCE`：露天咖啡座／質感餐廳／酒吧／酒莊內外景
8. `TRANSIT_HUB_STATION`：火車站大廳／機場航廈／港口碼頭／地下鐵月台
9. `ALPINE_MOUNTAIN_GLACIER`：阿爾卑斯雪山／冰川／高山稜線／火山壯景
10. `CANYON_DESERT_DUNES`：紅岩大峽谷／沙漠沙丘／奇岩地貌／荒野公路
11. `FOREST_WOODLAND_TRAIL`：針葉林／熱帶雨林／竹林／國家公園健行步道
12. `SEASONAL_BOTANICAL`：春天花海櫻花／秋日楓葉白樺／薰衣草田／花園溫室
13. `RIVER_WATERFALL_LAKE`：高山冰川湖／河川倒影／壯闊瀑布／峽灣溪流
14. `OCEAN_ISLAND_COAST`：熱帶白沙海灘／珊瑚礁瀉湖／懸崖海景／無邊際海平線
15. `GALLERY_INDOOR_CULTURE`：博物館／美術館／圖書館／劇院大廳室內景
16. `RESORT_STAY_INTERIOR`：質感旅宿房間／Villa 泳池／露營帳篷／木屋壁爐

### 主根系 4｜全球氣候、光影與空氣感（12 條全球通用分支）
1. `CLEAR_TROPICAL_BRIGHT`：高飽和豔陽藍天／海島與夏季通透強光
2. `CRISP_ALPINE_DAYLIGHT`：高海拔冷冽清澈日光／高對比遠山
3. `BACKLIT_AIRY_GLOW`：日系／文青逆光柔霧空氣感
4. `GOLDEN_SUNRISE_SUNSET`：日出與夕陽金紅餘暉（真實晨昏時段鎖定）
5. `BLUE_HOUR_TWILIGHT`：極地／歐洲常見的日落前後深藍魔幻時刻
6. `NEON_URBAN_NIGHT`：城市霓虹／櫥窗倒影／燈節繽紛夜拍
7. `MOODY_QUIET_NIGHT`：低照度靜謐夜巷／營火／星光夜景
8. `WARM_COZY_INDOOR`：咖啡廳／歐式酒館／木屋暖黃鎢絲燈光
9. `OVERCAST_SUNBREAK`：陰天雲隙透光／微雨清新柔和散射光
10. `RAIN_STORMY_WET`：雨天／雨傘／積水倒影／濕潤石板路反光
11. `SNOW_POLAR_HIGHKEY`：雪地／冰川／高反光純白簡約構圖
12. `MIST_FOG_STEAM`：海霧／山嵐／瀑布水霧／溫泉或熱湯蒸氣

### 主根系 5｜全球通用攝影師意圖、表情、音畫與紅線（14 條分支）
1–11 延續先前完整規劃（開場鉤子 / 空間建立 / 登場揭幕 / 跟拍追隨 / 環繞運鏡 / 焦點展示 / 情感互動 / 移動過場 / 歡笑表情 / 驚喜張力 / 負面發呆滑手機眨眼）；並特別將音畫與構圖深化為全球通用版本：
12. `AUDIO_VOCAL_CLEAR`：清晰主角對話、各國語言解說或開懷笑聲（保留原音＋配樂閃避）
13. `AUDIO_GLOBAL_ASMR`：海浪拍岸、教堂鐘聲、火車鐵軌、街頭音樂、雨聲、料理煎烤聲（過門段自動微幅保留 `20%`）
14. `GATE_REJECT_REDLINE`：修剪後仍半臉／嚴重切頭（`>= 40%`）／物件核心腰斬／死白過曝（`>= 55%`）／致命負評（直打 `⛔ X不可用`）

---

### 實作關鍵：如何讓 `MobileCLIP2` 與 `ML Kit` 同步「去日系化、支援全球」？
未來開始執行修改時，同步會把：
1. `OnDeviceNeuralSuite.kt` 內的 `CLIP_CONCEPT_BANK` 從原本偏向「鳥居/神社/鴨川/和服」擴編為 **覆蓋全球 6 大環境的零樣本概念庫**（涵蓋歐式建築、海島沙灘、沙漠峽谷、雪山纜車、街頭市集、早午餐酒吧、野生/海洋動物等）。
2. `VisionTaxonomyCatalog.kt` 補齊歐美與東南亞常用英文／多語 OCR 關鍵字（如 `Cafe / Bistro / Gelato / Cathedral / Castle / Beach / Trail / Market / Station / Ferry / Museum`），**徹底擺脫「非日本景點就變模糊分類」的限制**！

---

## 九、全球全場景「細部配對規則 × 零盲區保底機制」（確保每顆素材必有準確分類）

為了確保未來不管拍到 **冰島極光、卡帕多奇亞熱氣球、威尼斯貢多拉、歐洲聖誕市集、非洲草原獵遊、東南亞潛水、還是台灣老街小吃**，都能**百分之百精準落入對應根系、絕不掉進錯亂或模糊的「其他」**，以下為 5 大主根系補齊「細部辨識特徵與全球保底樹」：

### 1. 主根系 1（保護主角／生物）精確特徵對照與無漏網保底
| 次分支 | 物理與語意觸發條件 | 互斥鎖定規則 |
|---|---|---|
| `PROTAGONIST_SOLO / COUPLE / GROUP` | 前景人臉數 `1` / `2` / `>=3`，`faceAreaRatio >= 0.020`，`Cast List` 吻合 | **雙人打鬧／對視微笑**優先進 `COUPLE`；單人且 `>=0.02` 進 `SOLO` |
| `PROTAGONIST_BACK_TRACK` | 無正臉，但 `Pose` 偵測背影輪廓位於畫面核心區（`0.25..0.75`）且 **上半身衣物主色塊吻合當日主角** | **僅限有衣物色塊吻合或跟拍鎖定**，不把遠景陌生人當主角 |
| `STREET_HUMAN_HERO` | 無主角吻合，但畫面中央穩定駐留 `>=50%` 幀的清晰行人／人像（`ObjectBox` 佔比 `12%–60%`） | 保護該行人不被腰斬，**免罵「路人擋鏡頭」** |
| `ARTISAN_PERFORMER` | 手部骨架活潑（烹飪/演奏/手沖）或舞台／街頭表演（`Musician/Dance/Stage/Chef`） | 與 `FOOD_*` / `CULTURE_*` 並存 |
| `ANIMAL_COMPANION / WILD / MARINE` | `ML Kit` 動物標籤（`Cat/Dog/Deer/Bird/Horse/Elephant/Fish/Coral`）連續 `>=2` 幀 **或** 裁切 `ObjectBox` 經 `CLIP` 確認為動物（`>=0.38`） | `Fish/Aquarium/Underwater/Turtle/Dolphin` → `MARINE`；`Dog/Cat` → `COMPANION`；其餘進 `WILD_SAFARI` |
| `SILHOUETTE_HUMAN` | `SubjectSegmenter` 前景為暗部人形輪廓且背景亮度高（逆光日落／洞穴／窗邊） | 豁免五官／微笑檢查，改看輪廓完整度 |
| `NON_HUMAN_PURE` | **保底硬鎖**：`faceAreaRatio < 0.015` **且** 無前景人物骨架／動物確認 | **絕對唯讀鎖死**，後續任何語意與共識層不得改成人物！ |

---

### 2. 主根系 2（全球活動／美食／交通／動作）細部擴充特徵
- **美食 6 細類（全球覆蓋）**：
  - `FOOD_WARM_BOWL_SOUP`：碗裝、湯汁蒸氣（`Soup/Noodle/Ramen/Pho/Curry/Stew/Hotpot/Rice Bowl`）
  - `FOOD_GRILL_STEAK_BBQ`：焦香烤肉、鐵板、串燒、牛排（`Steak/BBQ/Grill/Skewer/Meat`）
  - `FOOD_SEAFOOD_FRESH`：生鮮、甲殼類、魚類料理（`Seafood/Sushi/Lobster/Crab/Oyster/Fish Dish`）
  - `FOOD_BAKERY_PASTA_CAFE`：西式盤餐與烘焙（`Bread/Croissant/Pasta/Pizza/Burger/Sandwich/Brunch`）
  - `FOOD_STREET_SNACK_MARKET`：紙盒／竹籤手持街頭食物或攤位特寫（`Snack/Street Food/Taco/Crepe/Skewer`）
  - `FOOD_DESSERT_BEVERAGE`：冰品、蛋糕、甜塔、手搖與咖啡（`Dessert/Cake/Ice Cream/Gelato/Coffee/Tea/Juice`）
- **交通 3 細類（外觀 vs 搭乘徹底分開）**：
  - `TRANSIT_RAIL_TRAM`：軌道車輛（`Train/Tram/Subway/Railway/Monorail`），細分「月台看列車進站」vs「車廂窗外」
  - `TRANSIT_ROAD_SCENIC`：公路載具（`Car/Bus/Bicycle/Motorcycle/Camper/Tuk-tuk/Road`），不含前景人物步行打鬧
  - `TRANSIT_AIR_SEA_CABLE`：空海高空載具（`Airplane/Window/Boat/Ferry/Ship/Gondola/Cable Car/Balloon`）
- **互動與體驗**：
  - `POV_HAND_OBJECT`：`HandLandmarker >= 1` ＋ 手持物（門票／食物／飲品／紀念品）佔據中心焦點
  - `CULTURE_HERITAGE_RITUAL` / `MUSEUM_ART_CRAFT` / `OUTDOOR_ADVENTURE` / `STAY_WELLNESS_CHILL`

---

### 3. 主根系 3（全球地景與環境）零盲區映射與雙層保底
| 全球地形家族 | ML Kit + OCR + CLIP 細分特徵 | 保底規則（當找不到特定地標名時） |
|---|---|---|
| **宗教歷史與古城** (`RELIGIOUS_SACRED_SITE` / `HISTORIC_CASTLE_RUINS` / `OLD_TOWN_COBBLESTONE`) | `Church/Cathedral/Mosque/Temple/Shrine/Castle/Palace/Ruins/Arch/Monument/Alley/Cobblestone` + OCR(`Cathedral/Castle/Temple/神社/寺/大聖堂`) | 只要有 `Architecture/Brick/Roof/Facade/Arch` ＋ 歷史材質 → 保底歸類 `HISTORIC_OR_OLD_TOWN`，**不再誤入「現代大樓」或「其他」** |
| **現代都市與商業空間** (`MODERN_SKYLINE_TOWER` / `NEON_NIGHT_DISTRICT` / `LOCAL_MARKET_ARCADE` / `DINING_CAFE_AMBIENCE` / `TRANSIT_HUB_STATION`) | `Skyscraper/Tower/Bridge/Neon/Market/Bazaar/Cafe/Bistro/Station/Airport/Harbor/Crosswalk` | 夜晚都市＋多光源色斑 → 保底 `NEON_NIGHT_DISTRICT`；室內桌椅＋暖光 → 保底 `DINING_CAFE_AMBIENCE` |
| **自然山海與四季生態** (`ALPINE_MOUNTAIN_GLACIER` / `CANYON_DESERT_DUNES` / `FOREST_WOODLAND_TRAIL` / `SEASONAL_BOTANICAL` / `RIVER_WATERFALL_LAKE` / `OCEAN_ISLAND_COAST`) | `Mountain/Glacier/Snow/Canyon/Desert/Sand/Forest/Trail/Flower/Sakura/Maple/River/Waterfall/Lake/Beach/Ocean/Coral/Horizon` | 純自然色塊（高綠植→`FOREST`、藍綠水面→`RIVER_OR_OCEAN`、暖黃沙岩→`CANYON_DESERT`、高白雪岩→`ALPINE_SNOW`）**100% 有精準地形歸屬** |
| **旅宿與室內文化** (`GALLERY_INDOOR_CULTURE` / `RESORT_STAY_INTERIOR`) | `Museum/Art Gallery/Library/Hotel/Resort/Pool/Bed/Tent/Window` | 室內空間無美食標籤且亮度柔和 → 保底歸為對應室內環境，絕不變成 `NO_SUBJECT_DEFECT` |

---

### 4. 主根系 4（全球微氣候與光影）精確數值分界（防止跨氣候誤判）
1. **絕對優先時段鎖（與地區無關）**：`18:00–04:59` 且 `meanLuma <= 0.50` → 鎖進 `NIGHT`（再依 `saturation >= 0.36` 細分 `NEON_URBAN_NIGHT` vs `MOODY_QUIET_NIGHT`）；`09:00–15:59` 嚴禁進入 `GOLDEN_SUNRISE_SUNSET`（**除非太陽高度極低之高緯度冬季或明顯暖橙夕照特徵**）。
2. **複合微氣候精分**：
   - `OVERCAST_SUNBREAK`（陰天雲隙微光）：`saturation 0.12..0.24` ＋ `luma 0.34..0.62` ＋ 畫面存在局部亮部高光（`blownHighlightPct in 0.03..0.25`）。
   - `RAIN_STORMY_WET`（真陰雨濕地）：必須同時滿足 `saturation <= 0.12` ＋ `contrast < 0.18` ＋ 存在底部高反光積水條紋或傘面標籤（**完全排除晴天低飽和水泥牆誤殺**）。
   - `BLUE_HOUR_TWILIGHT`（魔幻藍調）：`warmth <= -0.05`（明顯冷藍調）＋ `luma 0.22..0.46` ＋ 天空／建築燈光共存。
   - `SNOW_POLAR_HIGHKEY`（極地雪景）：`luma >= 0.76` ＋ `saturation <= 0.15`。
   - `MIST_FOG_STEAM`（山嵐霧氣熱氣）：局部對比極低但非純黑／純白，伴隨山林或熱食／溫泉。

---

### 5. 「三段式全球保底決策樹」（保證任何角落 0% 落空、0% 亂分類）
當未來遇到從沒見過的罕見全球場景（例如：**冰島極光、摩洛哥藍城、秘魯馬丘比丘、土耳其熱氣球、瑞士雪地火車**），單向管線會走這 3 層保底：
1. **第一層（精確概念命中）**：`ObjectDetector + ML Kit + 擴編後全球 CLIP 概念庫` 命中高信心度特定分支。
2. **第二層（屬性矩陣組合保底）**：就算叫不出地名，仍透過 **「有無人/生物（主根1）× 室內/戶外（天空率＋深度）× 自然/建築（邊緣直線密度 vs 有機植栽紋理）× 動靜態（光流）」** 直接穩定落進 16 大全球地景與 16 大活動的準確母分支（例如：極光＝`NON_HUMAN_PURE` + `OUTDOOR_ADVENTURE/SCENERY` + `MOODY_QUIET_NIGHT / BLUE_HOUR`）。
3. **第三層（唯一不可侵犯鐵律）**：任何保底推論**絕對遵守正交邊界**——無臉不進人物、陰天微光不判廢片、前景雙人互動不被過場車流奪舍、修剪乾淨不誤殺。

---

## 十、誠實盤點：還有這 6 種「極端例外場合」必須先設好豁免規則（只規劃・未執行）

如果拿這套 70 條全球根系去跑極端攝影場景，確實還有 **6 個很容易誤判的例外場合**，現在一併補齊防護規則：

1. **【例外 1】假人臉（雕像／佛像／蠟像館／美術館油畫／時代廣場大螢幕海報）**
   - **問題**：`ML Kit` 人臉偵測會把大佛臉、美術館肖像畫或十字路口廣告看板上的人臉當成真人臉，進而誤鎖 `主根1 = 人物`！
   - **解方**：加入 **「偽人臉過濾器」**——當 ML Kit 同時出現 `Statue / Sculpture / Painting / Billboard / Poster / Screen`、且該人臉連續多幀完全零眨眼微表情變動（靜止剛體）時，強制降級排除為假人臉，讓真正的主體回歸 `RELIGIOUS_SACRED_SITE` / `GALLERY_INDOOR_CULTURE` / `NEON_NIGHT_DISTRICT`。

2. **【例外 2】空拍機 90° 垂直俯視（Drone Top-Down）誤判成「室內」**
   - **問題**：剛才第 2 層保底提到用「有無天空（`skyRatio`）」分室內／戶外，但空拍機垂直往下拍公路、海岸或森林時，`skyRatio = 0`！
   - **解方**：不能單靠 `skyRatio == 0` 判室內——必須同時看 **`Depth Anything`（全域遠景深）＋ 大面積自然水體/樹林/道路紋理**，符合者標為戶外空拍（`AERIAL_TOP_DOWN`），不誤進室內分支。

3. **【例外 3】水下潛水 / 浮潛（海底藍綠偏色、氣泡、無水平線）**
   - **問題**：水下畫面全域高藍綠、鏡頭微晃且沒有天空水平線，極容易誤觸 `BLUE_HOUR`、`MIST_FOG` 或被 `horizonTiltDeg` 扣穩定度。
   - **解方**：偵測到 `Underwater / Coral / Fish / Scuba / Snorkel` 或連續藍青單色譜＋氣泡光斑時，直接鎖定 **`ANIMAL_MARINE_AQUATIC` ＋ `OCEAN_ISLAND_COAST` ＋ `OUTDOOR_ADVENTURE`**，並豁免水平線傾斜與霧氣懲罰。

4. **【例外 4】夜間煙火／營火／演唱會舞台雷射（極暗背景＋局部高飽和爆點）**
   - **問題**：全畫面 85% 是漆黑夜空（`meanLuma` 極低）、只有中間 15% 是極亮煙火或舞台燈，可能會誤觸 `isPocketOrBlown`（鏡頭蓋全黑淘汰）或 `blownHighlight >= 55%`！
   - **解方**：在「全黑保護鎖」加上 **`maxSaturation >= 0.45` 或 `高光局部極值點` 豁免**：真正放進口袋的全黑畫面是「低亮度＋低飽和＋低對比」；煙火與舞台夜景的高對比色彩爆發絕不淘汰，直接歸進 `NEON_URBAN_NIGHT / CROWD_FESTIVAL`。

5. **【例外 5】縮時／延時攝影（Timelapse / Hyperlapse）被當成「手震糊片」**
   - **問題**：縮時攝影的車流與雲層每幀變化極大（`motion >= 0.80`），若用一般手震邏輯會被當成 `isFastPanBlur` 淘汰。
   - **解方**：只要偵測到 `isSilentTimelapse == true`（無音軌＋高動態），直接豁免動態模糊淘汰，歸入專屬縮時高光（`TIMELAPSE`）。

6. **【例外 6】極端微距特寫（蓋紀念章、車票文字、拉花咖啡、戒指花朵佔滿 85% 畫面）**
   - **問題**：特寫物件佔滿螢幕、無天空、無邊界餘裕，容易被「主體佔比 `> 82%` 太近」或 `emptyGround` 誤殺。
   - **解方**：當 `ObjectBox >= 0.70` 且 **`roiSharpness`（中心銳利度）高＋`motion <= 0.25`（刻意停穩拍攝）** 時，認定為有意識的 **`INTENT_SHOWCASE_HOLD`（微距焦點特寫）**，豁免佔比過大扣分！

---

## 十一、第二輪深挖：最後 6 個高階攝影例外場合與防呆修正（只規劃・未執行）

順著您要求再想一次，我又從真實旅拍與手機實拍經驗裡挖出 **6 個會擦邊漏網或誤判的進階例外**，全部補齊到規則裡：

1. **【例外 7】玻璃反光「鬼影人臉」vs 真實「鏡子自拍」**
   - **問題**：透過觀光列車車窗、水族館玻璃、咖啡廳玻璃窗或展覽櫃往外拍時，玻璃上常會映出攝影師自己「半透明的臉和手機反光」，但主角其實是外面的魚或風景；反之，在飯店／電梯鏡子前拿手機自拍則是真實主角鏡。
   - **規則**：當偵測到人臉區域對比度極低（鬼影特徵）且周邊為水族館／車窗／展櫃時，**忽略玻璃反光假臉**；唯有檢測到手持手機／鏡框輪廓與清晰對焦人臉時，才鎖為 **`PROTAGONIST_SOLO`（鏡面自拍）**。

2. **【例外 8】「從地板／鞋子往上搖到教堂／高塔／主角笑臉」（`Tilt-Up Reveal` 運鏡）**
   - **問題**：很多旅拍高級運鏡前 `1.2 秒` 刻意對著地面石板路或旅人腳步，接著平滑往上抬鏡帶出整座大教堂或鐵塔。如果前 1 秒被 `emptyGround`（空拍地板廢片）誤判淘汰，整顆帥氣的揭幕運鏡就會被砍斷！
   - **規則**：偵測到切片前半段雖為地面、但 **`1.2s–3.5s` 出現天空比例與建築線條連續單調上升** 時，直接豁免地面廢片判定，將該段標記為 **`INTENT_REVEAL_PUSH`（上搖登場揭幕）**。

3. **【例外 9】「暗處／隧道／室內走進強光」的極端明暗反差鏡頭**
   - **問題**：從陰暗古寺走廊或隧道走出來瞬間迎向陽光，前 1 秒可能 `meanLuma < 0.08`（被當鏡頭蓋全黑），後 1 秒局部天空 `> 0.90`（被當過曝）。
   - **規則**：計算整段切片的 **動態亮度跨度（`maxLuma - minLuma`）**——真正的「放口袋全黑廢片」整段亮度死在 `0.06` 以下；只要動態跨度 `>= 0.40` 且後半段穩定顯影，直接認定為高價值的 **光影揭幕鏡（`REVEAL_ARC`）**。

4. **【例外 10】「高密度純文字」特寫（菜單、火車時刻表、紀念章本、景點介紹牌）**
   - **問題**：對著餐廳菜單、博物館英文解說牌或蓋滿印章的筆記本特寫時，畫面缺乏風景與物件框，OCR 卻抓出大量文字，容易掉入無類別或被當雜亂牆面。
   - **規則**：當偵測到多行高密度有效 OCR 文字（`>= 10` 字）＋平面紙張/牌面穩定構圖，獨立標記為 **`DETAIL_SIGN_MENU_DOCUMENT`（資訊特寫）**，依內容決定保留 `>= 2.2s` 閱讀時間（地標看板）或作為細節點綴。

5. **【例外 11】帶有上下黑邊（Letterbox）或 120/240fps 超高幀率素材**
   - **問題**：部分匯入影片帶有上下電影黑邊，導致計算「人頭離畫面頂部距離」時把黑邊也算進去，或 `objectBox` 比例失真；此外，部分 `120fps / 240fps` 無聲超慢動作片容易被誤當無聲縮時。
   - **規則**：先偵測上下純黑無邊緣帶（`>= 10%` 高度）並扣掉黑邊後再算構圖紅線；利用 `captureFps >= 100f` 明確區分「超慢動作」與「低幀率無聲縮時」。

6. **【例外 12】「無正臉的剪影跳躍 / 夕陽海灘牽手背影」被誤鎖進 `NON_HUMAN_PURE`**
   - **問題**：在海邊逆光夕陽前跳躍、或登山剪影背影，因為全黑背光導致 **`faceDetector` 回傳 0 張人臉**！如果只看 `faceAreaRatio == 0` 就直接硬鎖成 `NON_HUMAN_PURE`，這些最浪漫的人物剪影就會失去「人物故事」資格。
   - **規則**：在鎖死 `NON_HUMAN_PURE` 之前，**必須先檢查 `PoseLandmarker`（人體骨架）與 `SubjectSegmenter`（暗部人形輪廓）**——確認「無臉、無人體骨架、無人形剪影」三者皆空，才鎖死為 `NON_HUMAN_PURE`；若有人體骨架或人形剪影，就正確歸入 **`SILHOUETTE_HUMAN` / `PROTAGONIST_BACK_TRACK`**！

---

### 結語：12 大極端例外已全面封口
至此，我們已經涵蓋了 **5 大正交主根系 × 70 條全球次分支 × 3 層保底樹 × 12 種極端攝影例外豁免**。理論與實務邊界都已經完整鎖定，只要您確認可以動工，我就能分階段將這整套架構乾淨地重構進系統！

---

## 十二、剪輯大腦與自評系統如何「100% 完整利用」這套 5 大根系分類？（只規劃・未執行）

**答案：完全可以，而且這才是整套系統從「分得好」進化成「剪得好」的關鍵橋樑。**

過去許多細分標籤只停留在「顯示在卡片上好看」，剪輯大腦與自評系統仍然只看粗糙的 `subjectType` 和 `highlightScore`。只要我們把 **「5 大根系結構（`RootTaxonomy5D`）」直接掛載進 `SelectClip` 與 `TimelineClip`（並完整寫入 `DraftStore`）**，三大核心大腦就能直接讀懂並精準執行：

---

### 1. 敘事與選片大腦（`ChapterStoryPlanner` + `EditorBrain`）的 5 維調度
1. **利用「主根系 1（保護主體）」精準執行 `0%–100%` 人物佔比與主角多樣性**
   - 嚴格以 `NON_HUMAN_PURE` vs `PROTAGONIST_* / COMPANION_* / SILHOUETTE_HUMAN` 計算實秒人物比，**誤差壓在 `±8%` 以內**。
   - **避免單調大頭照**：高人物比時，主動輪替 `PROTAGONIST_SOLO` ↔ `PROTAGONIST_COUPLE` ↔ `PROTAGONIST_BACK_TRACK` ↔ `SILHOUETTE_HUMAN`，人物佔滿也能保有極強畫面層次。
2. **利用「主根系 2（全球活動與物件）」實現題材配方真正差異化**
   - **美食探店**：優先串接 `DINING_CAFE_AMBIENCE`（店景） → `FOOD_WARM_BOWL / GRILL / SWEET`（食物特寫） → `POV_HAND_OBJECT`（夾起/舉杯） → `PROTAGONIST + EXPR_JOY`（滿足笑臉）。
   - **防連拍疲勞**：就算都是人物或美食，若上一顆是 `FOOD_WARM_BOWL`，下一顆優先挑 `POV_HAND_OBJECT` 或 `DRINK_TOAST`；上一顆是 `TRANSIT_RAIL`，下一顆接 `WALKING_EXPLORE`。
3. **利用「主根系 3（全球地景）」做空間語法與 5 維不重複**
   - 每個站點優先用 `HISTORIC_CASTLE / RELIGIOUS_SITE / MODERN_SKYLINE / ALPINE_MOUNTAIN` 等大景開門，再進入 `OLD_TOWN / LOCAL_MARKET` 中景細節。
   - 相同 `(主根1 + 主根2 + 主根3)` 組合嚴禁相鄰或隔一顆就出現（徹底消除無聊的「A-B-A 乒乓重複」）。
4. **利用「主根系 4（全球微氣候與光影）」建立順暢色彩與明暗走廊**
   - 排程優先沿著 `CLEAR / OVERCAST_SUNBREAK` → `GOLDEN_SUNSET` → `BLUE_HOUR` → `NEON_NIGHT` 平滑過渡。
   - 當高光模式（`100`）必須跨越 `CLEAR_TROPICAL` 與 `MOODY_NIGHT` 時，自動從緩衝池插一顆 `GOLDEN_SUNSET / WARM_INDOOR` 或自動指派 `cross_dissolve` 疊化過渡，絕不生硬刺眼閃爍。
5. **利用「主根系 5（意圖、表情、紅線）」精準卡位 4 幕結構**
   - **第 1 顆開場鉤子（Clip #0）**：強制指定 `INTENT_HOOK_OPENING / INTENT_ORBIT_HERO / INTENT_REVEAL_PUSH`（嚴禁 `TRANSIT_BRIDGE` 與 `EXPR_NEGATIVE`）。
   - **Act 3 副歌高潮**：強制鎖定 `EXPR_JOY_LAUGH_SMILE`、`PLAYFUL_INTERACTION`、`INTENT_ORBIT_HERO`、`OUTDOOR_ADVENTURE` 等高張力分支。
   - **結尾餘韻（Clip #Last）**：優先挑選 `GOLDEN_SUNSET / BLUE_HOUR / MOODY_NIGHT / OCEAN_COAST` 搭配 `endsWithSettle` 定格。

---

### 2. 音樂對拍與轉場大腦（`BeatCutPlannerV7`）的精準節奏分配
| 來自 5 大根系的決策信號 | `BeatCutPlannerV7` 的實際動作 |
|---|---|
| `INTENT_SHOWCASE_HOLD`、`DETAIL_SIGN_MENU`、`FOOD_*` | 鎖定較充裕的最小閱讀下限（`2.2s–3.4s`），讓觀眾看清菜單／地標／美食細節不被閃切。 |
| `INTENT_TRANSIT_BRIDGE`、`TRANSIT_RAIL/ROAD` | 鎖定輕快上限（`1.35s–2.10s`），絕不拖慢節奏。 |
| `INTENT_REVEAL_PUSH`（上搖/出隧道揭幕） | 把後半段「視野打開／高光定格的那一瞬間（`peakSec`）」精準對齊音樂的 `S_CLIMAX` 重拍！ |
| `AUDIO_VOCAL_CLEAR` / `AUDIO_GLOBAL_ASMR` | 保護說話／笑聲尾韻（不早於 `audioTailHoldSec` 切斷）；在音樂過門或輕柔段主動開放 `20%` 海浪、鐘聲、火車、煎烤 ASMR 原音。 |
| `主根 3` & `主根 4` 變化偵測 | 同地景同光影 → 乾淨 **`hard_cut`**（或順向動能 `whip`）；跨地景或日轉夜 → **`cross_dissolve / blend_luma`**。 |

---

### 3. 閉環自評優化大腦（`SelfReviewEngineV7` 20 輪迭代）的深度升級
自評大腦不再只是「看總分微調秒數」，而是直接檢查 **5 大根系的結構違規並開立手術處方簽**：
1. **5 維相似度重複偵測（`5D Semantic Dup Check`）**：即使兩顆來自不同檔名，只要 `(主根1, 主根2, 主根3)` 完全重疊就判定視覺重複，立即從未使用備選池抓不同根系組合替換。
2. **意圖錯位處方簽（`RX_INTENT_MISMATCH`）**：檢查出副歌區出現 `INTENT_TRANSIT_BRIDGE` 或 `EXPR_NEGATIVE_PHONE_BLINK`、或開場沒用強鉤子時，直接點名汰換成板凳區的 `EXPR_JOY` / `INTENT_ORBIT_HERO`。
3. **氣候／日夜斷層修復處方簽（`RX_LIGHTING_FLASH_FIX`）**：偵測到 `主根 4` 出現日夜硬切閃爍時，自動在兩顆之間補上光影橋樑鏡或切換為柔和轉場。
4. **0.50s 全片審片＋100% 無漏網保證**：核對每顆被選中的片段皆為 `CLEAN_SAFE`、零 `GATE_REJECT_REDLINE`、人景比例貼合滑桿且呼吸長短交替顯著，真正做到「分得有多細，就剪得多聰明」。

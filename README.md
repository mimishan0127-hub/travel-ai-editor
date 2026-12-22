# Travel AI Editor — 專業旅遊自動化 AI 剪輯系統（Phase 1）

結合專業旅遊剪輯團隊 7 大思維（單一核心情緒、精選帶四色標籤、音樂樂句手術與 Silence Drop、Radio Cut、景別與視線連續性、五層音軌與 J/L-Cut、呼吸感演算法與 `-14 LUFS` 響度校準），專為個人旅遊自用打造的零月費、高資安自動化剪輯系統。

## 快速啟動

1. 確認 `.env` 中的 `DATA_DIR` 指向你的資料硬碟（預設 `D:\TravelAIEditorData`）。
2. 執行啟動腳本：
   ```powershell
   .\start-server.ps1
   ```
3. 在瀏覽器開啟 `http://127.0.0.1:8765`（手機請透過 **Tailscale** 加密內網連線並掃描一次性 QR Code 完成配對）。

## 換電腦與低配電腦降級
請參閱 [MIGRATION.md](./MIGRATION.md) 與一鍵初始化腳本 `setup-windows.ps1`。

import SwiftUI
import UIKit

@MainActor
struct ContentView: View {
    @StateObject private var model = AppModel()

    var body: some View {
        TabView {
            OverviewView(model: model)
                .tabItem { Label("概览", systemImage: "antenna.radiowaves.left.and.right") }
            RankView(model: model)
                .tabItem { Label("频段", systemImage: "list.number") }
            LabView(model: model)
                .tabItem { Label("实测", systemImage: "speedometer") }
            ToolsView(model: model)
                .tabItem { Label("工具", systemImage: "wrench.and.screwdriver") }
        }
        .tint(Color(red: 0.04, green: 0.36, blue: 1.0))
    }
}

// MARK: - 通用组件

private struct CardBox<Content: View>: View {
    let title: String?
    @ViewBuilder let content: () -> Content

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            if let title {
                Text(title.uppercased())
                    .font(.system(size: 11, weight: .semibold))
                    .tracking(1.2)
                    .foregroundStyle(.secondary)
            }
            content()
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(
            RoundedRectangle(cornerRadius: 16, style: .continuous)
                .fill(Color(.secondarySystemGroupedBackground))
        )
        .overlay(
            RoundedRectangle(cornerRadius: 16, style: .continuous)
                .stroke(Color(.separator).opacity(0.5), lineWidth: 0.5)
        )
    }
}

private struct KV: View {
    let k: String
    let v: String
    var body: some View {
        HStack(alignment: .top, spacing: 10) {
            Text(k).font(.system(size: 13)).foregroundStyle(.secondary).frame(width: 76, alignment: .leading)
            Text(v).font(.system(size: 13, weight: .medium)).textSelection(.enabled)
            Spacer(minLength: 0)
        }
    }
}

// MARK: - 概览

struct OverviewView: View {
    let model: AppModel

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 12) {
                    CardBox(title: "当前网络") {
                        KV(k: "运营商", v: model.matched?.name ?? model.carrierName)
                        KV(k: "PLMN", v: "\(model.mcc) / \(model.mnc)")
                        KV(k: "制式", v: model.radioTech)
                        KV(k: "数据版本", v: model.tables.version)
                        if let c = model.matched {
                            KV(k: "经验最优", v: "峰值 \(c.hint?.fastest ?? "-") ｜ 均衡 \(c.hint?.balanced ?? "-") ｜ 覆盖 \(c.hint?.coverage ?? "-")")
                        }
                        Button {
                            model.refreshCarrier()
                        } label: {
                            Label("重新识别", systemImage: "arrow.clockwise")
                                .font(.system(size: 13, weight: .medium))
                        }
                        .buttonStyle(.bordered)
                        .padding(.top, 2)
                    }

                    if let c = model.matched {
                        CardBox(title: "\(c.name) 频段部署") {
                            ForEach(c.rank.prefix(6)) { r in
                                HStack(alignment: .top, spacing: 8) {
                                    Text(model.tables.bandLabel(rat: r.rat, band: r.band))
                                        .font(.system(size: 13, weight: .semibold))
                                        .frame(width: 120, alignment: .leading)
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text("\(r.role) · 容量 \(r.score) · 覆盖 \(r.cov) · \(r.bw)MHz")
                                            .font(.system(size: 11.5))
                                            .foregroundStyle(.secondary)
                                        Text(r.note)
                                            .font(.system(size: 11))
                                            .foregroundStyle(.secondary)
                                            .fixedSize(horizontal: false, vertical: true)
                                    }
                                    Spacer(minLength: 0)
                                }
                                .padding(.vertical, 3)
                            }
                        }
                    }

                    CardBox(title: "平台边界（工程事实）") {
                        Text("""
                        iOS 不向第三方 App 开放基带的小区级数据（频段 / ARFCN / RSRP / SINR），也没有可用的下发通道来指令基带锁定频段 —— 频段选择在基带固件内部完成，AP 侧即使越狱也无此接口。

                        因此 iOS 端的"最快频段"由三条真实路径合成：
                        1）运营商部署先验（内置 31 家运营商、覆盖 30 个 LTE / 27 个 NR 频段的实测带宽与覆盖评级）；
                        2）Field Test 读数解码（把 *3001#12345#* 里看到的 ARFCN 抄进「工具」，立刻得出频段、频率与该频段在本运营商的排名）；
                        3）本机实测速率绑定（在「实测」页把当前频段与实测 Mbps 绑定，形成你自己的频段速度库，推荐排序会被实测覆盖）。

                        需要"直接锁频段"的设备操作请走 Android 端，那里有 AT 通道与制式控制两条真实通道。
                        """)
                        .font(.system(size: 12))
                        .foregroundStyle(.secondary)
                        .fixedSize(horizontal: false, vertical: true)
                    }
                }
                .padding(16)
            }
            .background(Color(.systemGroupedBackground))
            .navigationTitle("BandPilot")
        }
    }
}

// MARK: - 频段排行

struct RankView: View {
    let model: AppModel
    @State private var preferSpeed = true

    private var recs: [Recommendation] {
        model.recommendations(preferSpeed: preferSpeed)
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 12) {
                    CardBox(title: "排序策略") {
                        Picker("策略", selection: $preferSpeed) {
                            Text("峰值速率优先").tag(true)
                            Text("覆盖优先").tag(false)
                        }
                        .pickerStyle(.segmented)
                    }

                    CardBox(title: "推荐顺序（先验 + 实测加权）") {
                        ForEach(Array(recs.enumerated()), id: \.element.id) { idx, r in
                            HStack(alignment: .top, spacing: 10) {
                                Text(idx == 0 ? "★" : "\(idx + 1)")
                                    .font(.system(size: 12, weight: .bold, design: .rounded))
                                    .foregroundStyle(idx == 0 ? Color.accentColor : .secondary)
                                    .frame(width: 20, alignment: .leading)

                                VStack(alignment: .leading, spacing: 3) {
                                    Text(r.label)
                                        .font(.system(size: 13.5, weight: .semibold))
                                    Text("\(r.rank.role) · 综合 \(Int(r.finalScore)) · 容量 \(r.rank.score) · 覆盖 \(r.rank.cov) · \(r.rank.bw)MHz"
                                         + (r.measuredMbps.map { String(format: " · 实测 %.1f Mbps", $0) } ?? ""))
                                        .font(.system(size: 11.5))
                                        .foregroundStyle(.secondary)
                                }
                                Spacer(minLength: 0)
                            }
                            .padding(.vertical, 4)
                        }
                    }
                }
                .padding(16)
            }
            .background(Color(.systemGroupedBackground))
            .navigationTitle("频段排行")
        }
    }
}

// MARK: - 实测

struct LabView: View {
    let model: AppModel
    @State private var pickedID: String = ""
    @State private var manualInput: String = ""

    private var allRanks: [BandRank] {
        model.matched?.rank ?? []
    }

    private var currentPick: BandRank? {
        allRanks.first { $0.id == pickedID } ?? allRanks.first
    }

    /// 绑定目标：优先选中的内置频段；否则用「工具」页同款解码器解析手工输入（支持未收录运营商）
    private var bound: (rat: String, band: Int)? {
        if let p = currentPick { return (p.rat, p.band) }
        if let d = Arfcn.decode(manualInput, tables: model.tables).first, d.band > 0 {
            return (d.rat, d.band)
        }
        return nil
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 12) {
                    CardBox(title: "测速绑定频段") {
                        Text("测速前先选定你此刻认为手机所处的频段（用「工具」页的 Field Test 解码确认）。测速结果会写入该频段的实测库，直接参与排序。")
                            .font(.system(size: 11.5))
                            .foregroundStyle(.secondary)
                            .fixedSize(horizontal: false, vertical: true)

                        if allRanks.isEmpty {
                            Text("当前运营商未收录频段表，直接用下面的输入框填频段号或 ARFCN。")
                                .font(.system(size: 12))
                                .foregroundStyle(.secondary)
                        } else {
                            Picker("频段", selection: $pickedID) {
                                ForEach(allRanks) { r in
                                    Text(model.tables.bandLabel(rat: r.rat, band: r.band)).tag(r.id)
                                }
                            }
                            .pickerStyle(.menu)
                        }

                        HStack {
                            TextField("或手工输入 n78 / B3 / 630000", text: $manualInput)
                                .textFieldStyle(.roundedBorder)
                                .autocorrectionDisabled()
                                .textInputAutocapitalization(.never)
                                .font(.system(size: 13, design: .monospaced))
                            if let b = bound {
                                Text(model.tables.bandLabel(rat: b.rat, band: b.band))
                                    .font(.system(size: 12, weight: .medium))
                                    .foregroundStyle(Color.accentColor)
                            }
                        }

                        Button {
                            guard let b = bound else { return }
                            Task { await model.runSpeedTest(boundRat: b.rat, boundBand: b.band) }
                        } label: {
                            HStack {
                                if model.running { ProgressView().controlSize(.small) }
                                Text(model.running ? "测速中…" : "开始测速")
                            }
                            .frame(maxWidth: .infinity)
                        }
                        .buttonStyle(.borderedProminent)
                        .disabled(model.running || bound == nil)
                        .padding(.top, 4)

                        if let s = model.lastSpeed {
                            Text(s.short())
                                .font(.system(size: 13, weight: .medium, design: .monospaced))
                                .padding(.top, 2)
                        }
                    }

                    CardBox(title: "实测库（本机）") {
                        if model.measures.isEmpty {
                            Text("还没有记录。连一次测速就会生成。")
                                .font(.system(size: 12))
                                .foregroundStyle(.secondary)
                        } else {
                            ForEach(model.measures.sorted(by: { $0.ts > $1.ts }).prefix(12)) { m in
                                HStack(spacing: 10) {
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text(model.tables.bandLabel(rat: m.rat, band: m.band))
                                            .font(.system(size: 13, weight: .semibold))
                                        Text("\(m.carrierName) · \(AppModel.df.string(from: m.ts))")
                                            .font(.system(size: 11))
                                            .foregroundStyle(.secondary)
                                    }
                                    Spacer()
                                    Text(String(format: "%.1f↓", m.downMbps))
                                        .font(.system(size: 13, weight: .semibold, design: .monospaced))
                                    Button {
                                        model.deleteMeasure(m.id)
                                    } label: {
                                        Image(systemName: "trash")
                                            .font(.system(size: 12))
                                    }
                                    .buttonStyle(.plain)
                                    .foregroundStyle(.secondary)
                                }
                                .padding(.vertical, 3)
                            }
                        }
                    }

                    CardBox(title: "日志") {
                        Text(model.logLines.suffix(10).joined(separator: "\n"))
                            .font(.system(size: 10.5, design: .monospaced))
                            .foregroundStyle(.secondary)
                            .textSelection(.enabled)
                    }
                }
                .padding(16)
            }
            .background(Color(.systemGroupedBackground))
            .navigationTitle("实测")
            .onAppear {
                if pickedID.isEmpty, let f = allRanks.first { pickedID = f.id }
            }
        }
    }
}

// MARK: - 工具

struct ToolsView: View {
    let model: AppModel
    @State private var input: String = ""
    @State private var decoded: [Arfcn.Decoded] = []
    @State private var copied = false

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 12) {
                    CardBox(title: "Field Test 操作") {
                        Text("""
                        1. 打开电话 App，输入 *3001#12345#* 并拨号，进入 Field Test。
                        2. LTE：Serving Cell Info → 看 "Freq Band Indicator"（频段）或 "dl_earfcn"。
                        3. 5G：Nr Serving Cell Info / Nr Neighbor Cells → 看 "band" 或 "nrarfcn"。
                        4. 把看到的数字或频段号填到下面的解码器。

                        注意：iOS 18 的 Field Test 布局随版本变化，若找不到对应项，优先找含 "band" 或 "freq" 字样的行。
                        """)
                        .font(.system(size: 12.5))
                        .fixedSize(horizontal: false, vertical: true)

                        Button {
                            UIPasteboard.general.string = "*3001#12345#*"
                            copied = true
                        } label: {
                            Label(copied ? "已复制" : "复制 Field Test 号码", systemImage: "doc.on.doc")
                                .font(.system(size: 13, weight: .medium))
                        }
                        .buttonStyle(.bordered)
                    }

                    CardBox(title: "ARFCN / 频段解码器") {
                        HStack {
                            TextField("例如 630000、1650、n78、B3", text: $input)
                                .textFieldStyle(.roundedBorder)
                                .autocorrectionDisabled()
                                .textInputAutocapitalization(.never)
                                .font(.system(size: 14, design: .monospaced))
                            Button("解码") {
                                decoded = Arfcn.decode(input, tables: model.tables)
                            }
                            .buttonStyle(.borderedProminent)
                        }

                        ForEach(Array(decoded.enumerated()), id: \.offset) { _, d in
                            VStack(alignment: .leading, spacing: 3) {
                                Text(d.band > 0
                                     ? model.tables.bandLabel(rat: d.rat, band: d.band)
                                     : "未知频段")
                                    .font(.system(size: 13, weight: .semibold))
                                Text(d.note)
                                    .font(.system(size: 11.5))
                                    .foregroundStyle(.secondary)
                                    .fixedSize(horizontal: false, vertical: true)
                                if d.band > 0, let r = model.matched?.rank.first(where: { $0.rat == d.rat && $0.band == d.band }) {
                                    Text("在该运营商的评级：\(r.role) · 容量 \(r.score) · 覆盖 \(r.cov)")
                                        .font(.system(size: 11.5))
                                        .foregroundStyle(Color.accentColor)
                                }
                            }
                            .padding(.vertical, 4)
                        }
                    }

                    CardBox(title: "分享报告") {
                        ShareLink(item: model.reportText()) {
                            Label("导出实测报告", systemImage: "square.and.arrow.up")
                                .font(.system(size: 13, weight: .medium))
                        }
                        .buttonStyle(.bordered)
                    }
                }
                .padding(16)
            }
            .background(Color(.systemGroupedBackground))
            .navigationTitle("工具")
        }
    }
}

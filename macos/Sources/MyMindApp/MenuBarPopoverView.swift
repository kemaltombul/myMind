import AppKit
import MyMindCore
import SwiftUI

enum MyMindTheme {
    static let popoverBackground = Color(red: 0x18 / 255.0, green: 0x19 / 255.0, blue: 0x1C / 255.0)
    static let cardBackground = Color(red: 0x1E / 255.0, green: 0x1F / 255.0, blue: 0x22 / 255.0)
    static let elevatedBackground = Color(red: 0x23 / 255.0, green: 0x25 / 255.0, blue: 0x2A / 255.0)
    static let borderSubtle = Color.white.opacity(0.08)
    static let borderStrong = Color.white.opacity(0.15)
    static let primaryText = Color(red: 0xEC / 255.0, green: 0xEE / 255.0, blue: 0xF2 / 255.0)
    static let secondaryText = Color(red: 0x9E / 255.0, green: 0xA4 / 255.0, blue: 0xB0 / 255.0)
    static let mutedText = Color(red: 0x6F / 255.0, green: 0x76 / 255.0, blue: 0x84 / 255.0)
    static let accent = Color(red: 0x73 / 255.0, green: 0x93 / 255.0, blue: 0xE8 / 255.0)
    static let success = Color(red: 0x52 / 255.0, green: 0xB7 / 255.0, blue: 0x88 / 255.0)
    static let warning = Color(red: 0xE0 / 255.0, green: 0xA4 / 255.0, blue: 0x58 / 255.0)
    static let danger = Color(red: 0xE0 / 255.0, green: 0x6C / 255.0, blue: 0x75 / 255.0)
}

func isDefaultCategory(_ category: MyMindCore.Category) -> Bool {
    category.isDefault || DefaultCategory.allIds.contains(category.id)
}

struct SyncStatusPill: View {
    let status: SyncStatus
    let onTap: () -> Void

    var body: some View {
        Button(action: onTap) {
            HStack(spacing: 6) {
                indicator
                Text(label)
                    .font(.system(size: 11, weight: .medium))
                    .foregroundStyle(textColor)
                    .lineLimit(1)
            }
            .padding(.horizontal, 9)
            .padding(.vertical, 4)
            .background(pillBackground, in: Capsule())
            .overlay(
                Capsule()
                    .stroke(pillBorder, lineWidth: 1)
            )
        }
        .buttonStyle(.plain)
        .help(tooltip)
    }

    @ViewBuilder
    private var indicator: some View {
        switch status {
        case .syncing:
            ProgressView()
                .controlSize(.mini)
                .scaleEffect(0.65)
                .frame(width: 8, height: 8)
        case .idle:
            Circle()
                .fill(MyMindTheme.success)
                .frame(width: 6, height: 6)
        case .offlineSavedLocally:
            Circle()
                .fill(MyMindTheme.warning)
                .frame(width: 6, height: 6)
        case .error:
            Circle()
                .fill(MyMindTheme.danger)
                .frame(width: 6, height: 6)
        case .notConfigured:
            Circle()
                .fill(MyMindTheme.mutedText)
                .frame(width: 6, height: 6)
        }
    }

    private var label: String {
        switch status {
        case .notConfigured:
            return "Local only"
        case .idle:
            return "Synced"
        case .syncing:
            return "Syncing…"
        case .offlineSavedLocally:
            return "Offline — saved locally"
        case .error:
            return "Sync error"
        }
    }

    private var tooltip: String {
        switch status {
        case .notConfigured:
            return "Click to set up GitHub sync in Settings"
        case .idle(let lastSynced):
            if let lastSynced {
                return "Synced \(lastSynced.formatted(date: .abbreviated, time: .shortened)). Click to sync now."
            }
            return "Connected to GitHub Gist. Click to sync now."
        case .syncing:
            return "Syncing with GitHub Gist…"
        case .offlineSavedLocally:
            return "Offline — changes are saved locally. Click to retry sync."
        case .error(let message):
            return "\(message) (Click to open Settings)"
        }
    }

    private var textColor: Color {
        switch status {
        case .error:
            return MyMindTheme.danger
        case .offlineSavedLocally:
            return MyMindTheme.warning
        case .idle:
            return MyMindTheme.primaryText
        case .syncing, .notConfigured:
            return MyMindTheme.secondaryText
        }
    }

    private var pillBackground: Color {
        switch status {
        case .error:
            return MyMindTheme.danger.opacity(0.12)
        case .offlineSavedLocally:
            return MyMindTheme.warning.opacity(0.10)
        default:
            return MyMindTheme.cardBackground
        }
    }

    private var pillBorder: Color {
        switch status {
        case .error:
            return MyMindTheme.danger.opacity(0.35)
        case .offlineSavedLocally:
            return MyMindTheme.warning.opacity(0.30)
        default:
            return MyMindTheme.borderSubtle
        }
    }
}

struct SecondaryActionButtonStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.system(size: 12, weight: .medium))
            .foregroundStyle(MyMindTheme.primaryText)
            .padding(.horizontal, 10)
            .padding(.vertical, 5)
            .background(
                configuration.isPressed
                    ? MyMindTheme.elevatedBackground.opacity(0.8)
                    : MyMindTheme.elevatedBackground,
                in: RoundedRectangle(cornerRadius: 7, style: .continuous)
            )
            .overlay(
                RoundedRectangle(cornerRadius: 7, style: .continuous)
                    .stroke(MyMindTheme.borderSubtle, lineWidth: 1)
            )
    }
}

struct PrimaryActionButtonStyle: ButtonStyle {
    var isDisabled: Bool = false

    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.system(size: 12, weight: .semibold))
            .foregroundStyle(isDisabled ? MyMindTheme.mutedText : Color(red: 0x11 / 255.0, green: 0x13 / 255.0, blue: 0x18 / 255.0))
            .padding(.horizontal, 12)
            .padding(.vertical, 5)
            .background(
                isDisabled
                    ? MyMindTheme.elevatedBackground
                    : (configuration.isPressed ? MyMindTheme.primaryText.opacity(0.82) : MyMindTheme.primaryText),
                in: RoundedRectangle(cornerRadius: 7, style: .continuous)
            )
    }
}

struct CategoryMenuPicker: View {
    let categories: [MyMindCore.Category]
    @Binding var selection: String
    var maxWidth: CGFloat? = 138

    private var selectedName: String {
        categories.first(where: { $0.id == selection })?.name ?? DefaultCategory.sentencesName
    }

    var body: some View {
        Menu {
            ForEach(categories) { category in
                Button {
                    selection = category.id
                } label: {
                    if category.id == selection {
                        Label(category.name, systemImage: "checkmark")
                    } else {
                        Text(category.name)
                    }
                }
            }
        } label: {
            HStack(spacing: 5) {
                Text(selectedName)
                    .font(.system(size: 12, weight: .medium))
                    .foregroundStyle(MyMindTheme.primaryText)
                    .lineLimit(1)
                    .truncationMode(.tail)
                Image(systemName: "chevron.up.chevron.down")
                    .font(.system(size: 9, weight: .semibold))
                    .foregroundStyle(MyMindTheme.secondaryText)
            }
            .padding(.horizontal, 9)
            .padding(.vertical, 5)
            .frame(maxWidth: maxWidth, alignment: .leading)
            .background(MyMindTheme.elevatedBackground, in: RoundedRectangle(cornerRadius: 7, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 7, style: .continuous)
                    .stroke(MyMindTheme.borderSubtle, lineWidth: 1)
            )
        }
        .menuStyle(.borderlessButton)
        .menuIndicator(.hidden)
        .fixedSize(horizontal: maxWidth == nil, vertical: true)
    }
}

private enum PopoverModal: Identifiable, Equatable {
    case bulkPaste
    case editEntry(Entry)
    case newCategory
    case renameCategory(MyMindCore.Category)
    case deleteCategory(MyMindCore.Category)

    var id: String {
        switch self {
        case .bulkPaste:
            return "bulkPaste"
        case .editEntry(let entry):
            return "edit-\(entry.id)"
        case .newCategory:
            return "newCategory"
        case .renameCategory(let category):
            return "rename-\(category.id)"
        case .deleteCategory(let category):
            return "delete-\(category.id)"
        }
    }
}

public struct MenuBarPopoverView: View {
    @EnvironmentObject private var appState: AppState

    @State private var showingSettings = false
    @State private var draftText = ""
    @State private var draftCategoryId = DefaultCategory.sentencesId
    @State private var activeModal: PopoverModal?
    @FocusState private var isQuickAddFocused: Bool

    public init() {}

    public var body: some View {
        ZStack {
            MyMindTheme.popoverBackground
                .ignoresSafeArea()

            if showingSettings {
                SettingsView(onClose: { showingSettings = false })
            } else {
                mainContent
                    .disabled(activeModal != nil)
                    .accessibilityHidden(activeModal != nil)
            }

            if let modal = activeModal {
                Color.black.opacity(0.58)
                    .ignoresSafeArea()
                    .onTapGesture {
                        activeModal = nil
                    }

                modalCard(for: modal)
                    .padding(16)
            }
        }
        .frame(width: 380, height: 560)
        .preferredColorScheme(.dark)
        .background(
            PopoverWindowVisibilityObserver { isVisible in
                handlePopoverVisibilityChange(isVisible)
            }
            .frame(width: 0, height: 0)
            .allowsHitTesting(false)
        )
        .onChange(of: appState.categories) { _, _ in
            syncDraftCategorySelection()
        }
        .onChange(of: appState.selectedCategoryId) { _, newValue in
            if let newValue, appState.categories.contains(where: { $0.id == newValue }) {
                draftCategoryId = newValue
            }
        }
    }

    private var mainContent: some View {
        VStack(spacing: 0) {
            headerSection
                .padding(.horizontal, 14)
                .padding(.top, 12)
                .padding(.bottom, 10)

            if let bannerMessage = activeErrorBannerText {
                errorBanner(message: bannerMessage)
                    .padding(.horizontal, 14)
                    .padding(.bottom, 8)
            }

            quickAddCard
                .padding(.horizontal, 14)
                .padding(.bottom, 10)

            categoryFilterBar
                .padding(.bottom, 8)

            searchBar
                .padding(.horizontal, 14)
                .padding(.bottom, 8)

            Divider()
                .overlay(MyMindTheme.borderSubtle)

            ZStack(alignment: .bottom) {
                entryListArea

                if appState.undoDeletedEntry != nil {
                    undoBanner
                        .padding(.horizontal, 14)
                        .padding(.bottom, 10)
                        .transition(.move(edge: .bottom).combined(with: .opacity))
                }
            }
            .animation(.easeInOut(duration: 0.18), value: appState.undoDeletedEntry?.id)

            Divider()
                .overlay(MyMindTheme.borderSubtle)

            footerBar
                .padding(.horizontal, 14)
                .padding(.vertical, 10)
        }
    }

    private var headerSection: some View {
        HStack(spacing: 8) {
            Text("myMind")
                .font(.system(size: 16, weight: .semibold))
                .foregroundStyle(MyMindTheme.primaryText)

            Spacer(minLength: 8)

            SyncStatusPill(status: appState.syncStatus) {
                switch appState.syncStatus {
                case .notConfigured, .error:
                    showingSettings = true
                case .idle, .offlineSavedLocally:
                    Task {
                        await appState.syncNow()
                    }
                case .syncing:
                    break
                }
            }
        }
    }

    private var activeErrorBannerText: String? {
        if let localError = appState.lastErrorMessage, !localError.isEmpty {
            return localError
        }
        if case .error(let syncError) = appState.syncStatus, !syncError.isEmpty {
            return syncError
        }
        return nil
    }

    private func errorBanner(message: String) -> some View {
        HStack(spacing: 8) {
            Image(systemName: "exclamationmark.triangle.fill")
                .font(.system(size: 11))
                .foregroundStyle(MyMindTheme.danger)

            Text(message)
                .font(.system(size: 11))
                .foregroundStyle(MyMindTheme.primaryText)
                .lineLimit(2)
                .frame(maxWidth: .infinity, alignment: .leading)

            if case .error = appState.syncStatus, appState.lastErrorMessage == nil {
                Button("Settings") {
                    showingSettings = true
                }
                .buttonStyle(.plain)
                .font(.system(size: 11, weight: .semibold))
                .foregroundStyle(MyMindTheme.accent)
            } else {
                Button {
                    appState.lastErrorMessage = nil
                } label: {
                    Image(systemName: "xmark")
                        .font(.system(size: 10, weight: .semibold))
                        .foregroundStyle(MyMindTheme.secondaryText)
                }
                .buttonStyle(.plain)
                .help("Dismiss error")
            }
        }
        .padding(.horizontal, 10)
        .padding(.vertical, 7)
        .background(MyMindTheme.danger.opacity(0.12), in: RoundedRectangle(cornerRadius: 8, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 8, style: .continuous)
                .stroke(MyMindTheme.danger.opacity(0.30), lineWidth: 1)
        )
    }

    private var quickAddCard: some View {
        let canSubmit = !draftText.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty

        return VStack(alignment: .leading, spacing: 8) {
            ZStack(alignment: .topLeading) {
                if draftText.isEmpty {
                    Text("Write a sentence, idiom, or lyric…")
                        .font(.system(size: 13))
                        .foregroundStyle(MyMindTheme.mutedText)
                        .padding(.leading, 5)
                        .padding(.top, 1)
                        .allowsHitTesting(false)
                }

                TextEditor(text: $draftText)
                    .font(.system(size: 13))
                    .foregroundStyle(MyMindTheme.primaryText)
                    .scrollContentBackground(.hidden)
                    .focused($isQuickAddFocused)
                    .frame(minHeight: 54, maxHeight: 74)
                    .onKeyPress(keys: [.return], phases: .down) { press in
                        if press.modifiers.contains(.command) {
                            submitQuickAdd()
                            return .handled
                        }
                        return .ignored
                    }
            }
            .padding(8)
            .background(MyMindTheme.elevatedBackground, in: RoundedRectangle(cornerRadius: 8, style: .continuous))
            .overlay(
                RoundedRectangle(cornerRadius: 8, style: .continuous)
                    .stroke(
                        isQuickAddFocused ? MyMindTheme.accent.opacity(0.55) : MyMindTheme.borderSubtle,
                        lineWidth: 1
                    )
            )

            HStack(spacing: 8) {
                CategoryMenuPicker(
                    categories: appState.categories,
                    selection: $draftCategoryId,
                    maxWidth: 138
                )

                Spacer(minLength: 4)

                Button("Bulk Paste") {
                    activeModal = .bulkPaste
                }
                .buttonStyle(SecondaryActionButtonStyle())

                if activeModal == nil && !showingSettings {
                    addEntryButton(canSubmit: canSubmit)
                        .keyboardShortcut(.return, modifiers: .command)
                } else {
                    addEntryButton(canSubmit: canSubmit)
                }
            }
        }
        .padding(10)
        .background(MyMindTheme.cardBackground, in: RoundedRectangle(cornerRadius: 10, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 10, style: .continuous)
                .stroke(MyMindTheme.borderSubtle, lineWidth: 1)
        )
    }

    private func addEntryButton(canSubmit: Bool) -> some View {
        Button {
            submitQuickAdd()
        } label: {
            Text("Add")
        }
        .buttonStyle(PrimaryActionButtonStyle(isDisabled: !canSubmit))
        .disabled(!canSubmit)
        .help("Add entry (Cmd+Enter)")
    }

    private var categoryFilterBar: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 6) {
                categoryFilterPill(
                    title: "All",
                    count: appState.entryCount(for: nil),
                    isSelected: appState.selectedCategoryId == nil
                ) {
                    appState.selectedCategoryId = nil
                }

                ForEach(appState.categories) { category in
                    let isSelected = appState.selectedCategoryId == category.id
                    let isCustom = !isDefaultCategory(category)

                    customCategoryFilterItem(
                        category: category,
                        isSelected: isSelected,
                        isCustom: isCustom
                    )
                }

                Button {
                    activeModal = .newCategory
                } label: {
                    HStack(spacing: 3) {
                        Image(systemName: "plus")
                            .font(.system(size: 10, weight: .semibold))
                        Text("New")
                            .font(.system(size: 11, weight: .medium))
                    }
                    .foregroundStyle(MyMindTheme.secondaryText)
                    .padding(.horizontal, 9)
                    .padding(.vertical, 5)
                    .background(MyMindTheme.cardBackground, in: Capsule())
                    .overlay(
                        Capsule()
                            .stroke(MyMindTheme.borderSubtle, lineWidth: 1)
                    )
                }
                .buttonStyle(.plain)
                .fixedSize()
                .help("Create a custom category")
            }
            .padding(.horizontal, 14)
        }
    }

    @ViewBuilder
    private func customCategoryMenuItems(for category: MyMindCore.Category) -> some View {
        Button("Rename Category…") {
            activeModal = .renameCategory(category)
        }
        Button("Delete Category…", role: .destructive) {
            activeModal = .deleteCategory(category)
        }
    }

    @ViewBuilder
    private func customCategoryFilterItem(
        category: MyMindCore.Category,
        isSelected: Bool,
        isCustom: Bool
    ) -> some View {
        let pillRow = HStack(spacing: 2) {
            categoryFilterPill(
                title: category.name,
                count: appState.entryCount(for: category.id),
                isSelected: isSelected
            ) {
                appState.selectedCategoryId = category.id
            }

            if isCustom && isSelected {
                Menu {
                    customCategoryMenuItems(for: category)
                } label: {
                    Image(systemName: "ellipsis")
                        .font(.system(size: 10, weight: .semibold))
                        .foregroundStyle(MyMindTheme.primaryText)
                        .frame(width: 22, height: 24)
                        .background(MyMindTheme.elevatedBackground, in: Capsule())
                        .overlay(
                            Capsule()
                                .stroke(MyMindTheme.borderStrong, lineWidth: 1)
                        )
                }
                .menuStyle(.borderlessButton)
                .menuIndicator(.hidden)
                .fixedSize()
                .help("Manage \(category.name)")
            }
        }

        if isCustom {
            pillRow.contextMenu {
                customCategoryMenuItems(for: category)
            }
        } else {
            pillRow
        }
    }

    private func categoryFilterPill(
        title: String,
        count: Int,
        isSelected: Bool,
        action: @escaping () -> Void
    ) -> some View {
        Button(action: action) {
            HStack(spacing: 5) {
                Text(title)
                    .font(.system(size: 11, weight: isSelected ? .semibold : .medium))
                    .foregroundStyle(isSelected ? MyMindTheme.primaryText : MyMindTheme.secondaryText)
                    .lineLimit(1)

                Text("\(count)")
                    .font(.system(size: 10, weight: .medium))
                    .foregroundStyle(isSelected ? MyMindTheme.primaryText.opacity(0.85) : MyMindTheme.mutedText)
                    .monospacedDigit()
            }
            .padding(.horizontal, 10)
            .padding(.vertical, 5)
            .background(
                isSelected ? MyMindTheme.elevatedBackground : MyMindTheme.cardBackground,
                in: Capsule()
            )
            .overlay(
                Capsule()
                    .stroke(isSelected ? MyMindTheme.accent.opacity(0.6) : MyMindTheme.borderSubtle, lineWidth: 1)
            )
        }
        .buttonStyle(.plain)
        .fixedSize()
    }

    private var searchBar: some View {
        HStack(spacing: 7) {
            Image(systemName: "magnifyingglass")
                .font(.system(size: 12))
                .foregroundStyle(MyMindTheme.mutedText)

            TextField("Search entries…", text: $appState.searchQuery)
                .textFieldStyle(.plain)
                .font(.system(size: 12))
                .foregroundStyle(MyMindTheme.primaryText)

            if !appState.searchQuery.isEmpty {
                Button {
                    appState.searchQuery = ""
                } label: {
                    Image(systemName: "xmark.circle.fill")
                        .font(.system(size: 12))
                        .foregroundStyle(MyMindTheme.mutedText)
                }
                .buttonStyle(.plain)
                .help("Clear search")
            }
        }
        .padding(.horizontal, 10)
        .padding(.vertical, 6)
        .background(MyMindTheme.cardBackground, in: RoundedRectangle(cornerRadius: 8, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 8, style: .continuous)
                .stroke(MyMindTheme.borderSubtle, lineWidth: 1)
        )
    }

    @ViewBuilder
    private var entryListArea: some View {
        if appState.entries.isEmpty {
            VStack(spacing: 8) {
                Image(systemName: "quote.opening")
                    .font(.system(size: 20))
                    .foregroundStyle(MyMindTheme.mutedText)
                Text("No sentences yet. Add your first line above.")
                    .font(.system(size: 13))
                    .foregroundStyle(MyMindTheme.secondaryText)
                    .multilineTextAlignment(.center)
                    .padding(.horizontal, 24)
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        } else if appState.filteredEntries.isEmpty {
            VStack(spacing: 8) {
                let trimmedQuery = appState.searchQuery.trimmingCharacters(in: .whitespacesAndNewlines)
                if !trimmedQuery.isEmpty {
                    Text("No entries matching \"\(trimmedQuery)\".")
                        .font(.system(size: 13))
                        .foregroundStyle(MyMindTheme.secondaryText)
                        .multilineTextAlignment(.center)
                        .padding(.horizontal, 24)

                    Button("Clear Search") {
                        appState.searchQuery = ""
                    }
                    .buttonStyle(SecondaryActionButtonStyle())
                } else if let selectedId = appState.selectedCategoryId {
                    Text("No entries in \(appState.categoryName(for: selectedId)) yet.")
                        .font(.system(size: 13))
                        .foregroundStyle(MyMindTheme.secondaryText)
                        .multilineTextAlignment(.center)
                        .padding(.horizontal, 24)
                }
            }
            .frame(maxWidth: .infinity, maxHeight: .infinity)
        } else {
            ScrollView {
                LazyVStack(spacing: 8) {
                    ForEach(appState.filteredEntries) { entry in
                        EntryRowCard(
                            entry: entry,
                            categoryName: appState.categoryName(for: entry.categoryId),
                            onEdit: {
                                activeModal = .editEntry(entry)
                            },
                            onDelete: {
                                appState.deleteEntry(id: entry.id)
                            }
                        )
                    }
                }
                .padding(.horizontal, 14)
                .padding(.top, 10)
                .padding(.bottom, appState.undoDeletedEntry == nil ? 12 : 52)
            }
        }
    }

    private var undoBanner: some View {
        HStack(spacing: 10) {
            Image(systemName: "trash")
                .font(.system(size: 11))
                .foregroundStyle(MyMindTheme.secondaryText)

            Text("Entry deleted")
                .font(.system(size: 12, weight: .medium))
                .foregroundStyle(MyMindTheme.primaryText)

            Spacer()

            Button("Undo") {
                appState.undoDelete()
            }
            .buttonStyle(.plain)
            .font(.system(size: 12, weight: .semibold))
            .foregroundStyle(MyMindTheme.accent)
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 8)
        .background(MyMindTheme.elevatedBackground, in: RoundedRectangle(cornerRadius: 8, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 8, style: .continuous)
                .stroke(MyMindTheme.borderStrong, lineWidth: 1)
        )
        .shadow(color: .black.opacity(0.35), radius: 8, y: 3)
    }

    private var footerBar: some View {
        HStack(spacing: 8) {
            Button {
                appState.nextWallpaperNow()
            } label: {
                HStack(spacing: 5) {
                    Image(systemName: "arrow.triangle.2.circlepath")
                        .font(.system(size: 11, weight: .medium))
                    Text("Next Wallpaper")
                        .lineLimit(1)
                }
            }
            .buttonStyle(SecondaryActionButtonStyle())
            .help("Advance desktop wallpaper to the next entry")

            Spacer(minLength: 4)

            Button {
                showingSettings = true
            } label: {
                HStack(spacing: 5) {
                    Image(systemName: "gearshape")
                        .font(.system(size: 11, weight: .medium))
                    Text("Settings")
                        .lineLimit(1)
                }
            }
            .buttonStyle(SecondaryActionButtonStyle())

            Button("Quit") {
                appState.shutdown()
                NSApplication.shared.terminate(nil)
            }
            .buttonStyle(SecondaryActionButtonStyle())
        }
    }

    @ViewBuilder
    private func modalCard(for modal: PopoverModal) -> some View {
        switch modal {
        case .bulkPaste:
            BulkPasteModalView(
                categories: appState.categories,
                initialCategoryId: resolvedCategoryId(draftCategoryId),
                onCancel: { activeModal = nil },
                onImport: { rawText, mode, categoryId in
                    let added = appState.bulkAdd(rawText: rawText, mode: mode, categoryId: categoryId)
                    if added > 0 {
                        activeModal = nil
                        return true
                    }
                    return false
                }
            )

        case .editEntry(let entry):
            EditEntryModalView(
                entry: entry,
                categories: appState.categories,
                initialCategoryId: resolvedCategoryId(entry.categoryId),
                onCancel: { activeModal = nil },
                onSave: { text, categoryId in
                    if appState.updateEntry(id: entry.id, text: text, categoryId: categoryId) {
                        activeModal = nil
                        return true
                    }
                    return false
                }
            )

        case .newCategory:
            CategoryNameModalView(
                title: "New Category",
                actionTitle: "Create",
                initialName: "",
                onCancel: { activeModal = nil },
                onConfirm: { name in
                    if let created = appState.addCategory(name: name) {
                        draftCategoryId = created.id
                        activeModal = nil
                        return true
                    }
                    return false
                }
            )

        case .renameCategory(let category):
            CategoryNameModalView(
                title: "Rename Category",
                actionTitle: "Save",
                initialName: category.name,
                onCancel: { activeModal = nil },
                onConfirm: { name in
                    if appState.renameCategory(id: category.id, name: name) {
                        activeModal = nil
                        return true
                    }
                    return false
                }
            )

        case .deleteCategory(let category):
            DeleteCategoryModalView(
                category: category,
                onCancel: { activeModal = nil },
                onConfirmDelete: {
                    if appState.deleteCategory(id: category.id) {
                        syncDraftCategorySelection()
                        activeModal = nil
                    }
                }
            )
        }
    }

    private func submitQuickAdd() {
        let trimmed = draftText.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else {
            return
        }
        let targetCategory = resolvedCategoryId(draftCategoryId)
        if appState.addEntry(text: draftText, categoryId: targetCategory) {
            draftText = ""
        }
    }

    private func resolvedCategoryId(_ candidate: String) -> String {
        if appState.categories.contains(where: { $0.id == candidate }) {
            return candidate
        }
        if appState.categories.contains(where: { $0.id == DefaultCategory.sentencesId }) {
            return DefaultCategory.sentencesId
        }
        return appState.categories.first?.id ?? DefaultCategory.sentencesId
    }

    private func syncDraftCategorySelection() {
        draftCategoryId = resolvedCategoryId(draftCategoryId)
    }

    private func handlePopoverVisibilityChange(_ isVisible: Bool) {
        if isVisible {
            NSApp.activate()
            syncDraftCategorySelection()
            appState.onPopoverOpened()
        } else {
            activeModal = nil
            showingSettings = false
            isQuickAddFocused = false
        }
    }
}

private struct EntryRowCard: View {
    let entry: Entry
    let categoryName: String
    let onEdit: () -> Void
    let onDelete: () -> Void

    @State private var isCardHovered = false
    @State private var isDeleteHovered = false

    var body: some View {
        HStack(alignment: .top, spacing: 8) {
            Button(action: onEdit) {
                VStack(alignment: .leading, spacing: 7) {
                    Text(entry.text)
                        .font(.system(size: 13))
                        .foregroundStyle(MyMindTheme.primaryText)
                        .multilineTextAlignment(.leading)
                        .lineLimit(5)
                        .frame(maxWidth: .infinity, alignment: .leading)

                    Text(categoryName)
                        .font(.system(size: 10, weight: .medium))
                        .foregroundStyle(MyMindTheme.secondaryText)
                        .padding(.horizontal, 7)
                        .padding(.vertical, 2)
                        .background(MyMindTheme.elevatedBackground, in: Capsule())
                        .lineLimit(1)
                }
                .contentShape(Rectangle())
            }
            .buttonStyle(.plain)

            Button(action: onDelete) {
                Image(systemName: "trash")
                    .font(.system(size: 12))
                    .foregroundStyle(isDeleteHovered ? MyMindTheme.danger : MyMindTheme.mutedText)
                    .frame(width: 24, height: 24)
                    .background(
                        isDeleteHovered ? MyMindTheme.danger.opacity(0.14) : Color.clear,
                        in: RoundedRectangle(cornerRadius: 6, style: .continuous)
                    )
            }
            .buttonStyle(.plain)
            .onHover { hovering in
                isDeleteHovered = hovering
            }
            .help("Delete entry")
        }
        .padding(10)
        .background(
            isCardHovered ? MyMindTheme.elevatedBackground.opacity(0.85) : MyMindTheme.cardBackground,
            in: RoundedRectangle(cornerRadius: 10, style: .continuous)
        )
        .overlay(
            RoundedRectangle(cornerRadius: 10, style: .continuous)
                .stroke(isCardHovered ? MyMindTheme.borderStrong : MyMindTheme.borderSubtle, lineWidth: 1)
        )
        .onHover { hovering in
            isCardHovered = hovering
        }
    }
}

private struct ModalCardContainer<Content: View>: View {
    let title: String
    let onCancel: () -> Void
    @ViewBuilder let content: () -> Content

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack {
                Text(title)
                    .font(.system(size: 14, weight: .semibold))
                    .foregroundStyle(MyMindTheme.primaryText)
                Spacer()
                Button(action: onCancel) {
                    Image(systemName: "xmark")
                        .font(.system(size: 11, weight: .semibold))
                        .foregroundStyle(MyMindTheme.secondaryText)
                        .frame(width: 22, height: 22)
                        .background(MyMindTheme.elevatedBackground, in: Circle())
                }
                .buttonStyle(.plain)
                .keyboardShortcut(.cancelAction)
                .help("Close")
            }

            content()
        }
        .padding(14)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(MyMindTheme.cardBackground, in: RoundedRectangle(cornerRadius: 12, style: .continuous))
        .overlay(
            RoundedRectangle(cornerRadius: 12, style: .continuous)
                .stroke(MyMindTheme.borderStrong, lineWidth: 1)
        )
        .shadow(color: .black.opacity(0.45), radius: 18, y: 6)
    }
}

private struct BulkPasteModalView: View {
    let categories: [MyMindCore.Category]
    let onCancel: () -> Void
    let onImport: (String, BulkPasteMode, String) -> Bool

    @State private var rawText = ""
    @State private var mode: BulkPasteMode = .byLine
    @State private var categoryId: String
    @State private var didSubmit = false
    @FocusState private var isEditorFocused: Bool

    init(
        categories: [MyMindCore.Category],
        initialCategoryId: String,
        onCancel: @escaping () -> Void,
        onImport: @escaping (String, BulkPasteMode, String) -> Bool
    ) {
        self.categories = categories
        self.onCancel = onCancel
        self.onImport = onImport
        _categoryId = State(initialValue: initialCategoryId)
    }

    private var parsedCount: Int {
        BulkPasteParser.parse(rawText, mode: mode).count
    }

    var body: some View {
        ModalCardContainer(title: "Bulk Paste", onCancel: onCancel) {
            VStack(alignment: .leading, spacing: 10) {
                VStack(alignment: .leading, spacing: 5) {
                    Text("Split Mode")
                        .font(.system(size: 11, weight: .medium))
                        .foregroundStyle(MyMindTheme.secondaryText)

                    VStack(spacing: 5) {
                        modeOptionRow(.byLine, title: "One per line")
                        modeOptionRow(.byBlankLine, title: "Separated by blank lines (lyrics)")
                    }
                }

                HStack(spacing: 8) {
                    Text("Category")
                        .font(.system(size: 11, weight: .medium))
                        .foregroundStyle(MyMindTheme.secondaryText)
                    CategoryMenuPicker(categories: categories, selection: $categoryId, maxWidth: 210)
                    Spacer()
                }

                ZStack(alignment: .topLeading) {
                    if rawText.isEmpty {
                        Text(mode == .byLine
                             ? "Paste lines here — each non-empty line becomes a separate entry…"
                             : "Paste multi-line lyrics here — separate each entry with a blank line…")
                            .font(.system(size: 12.5))
                            .foregroundStyle(MyMindTheme.mutedText)
                            .padding(.leading, 5)
                            .padding(.top, 1)
                            .allowsHitTesting(false)
                    }

                    TextEditor(text: $rawText)
                        .font(.system(size: 12.5))
                        .foregroundStyle(MyMindTheme.primaryText)
                        .scrollContentBackground(.hidden)
                        .focused($isEditorFocused)
                        .frame(height: 150)
                        .onKeyPress(keys: [.return], phases: .down) { press in
                            if press.modifiers.contains(.command), parsedCount > 0 {
                                submitImport()
                                return .handled
                            }
                            return .ignored
                        }
                }
                .padding(8)
                .background(MyMindTheme.elevatedBackground, in: RoundedRectangle(cornerRadius: 8, style: .continuous))
                .overlay(
                    RoundedRectangle(cornerRadius: 8, style: .continuous)
                        .stroke(isEditorFocused ? MyMindTheme.accent.opacity(0.55) : MyMindTheme.borderSubtle, lineWidth: 1)
                )

                HStack {
                    Text(parsedCount == 1 ? "1 entry ready to add" : "\(parsedCount) entries ready to add")
                        .font(.system(size: 11))
                        .foregroundStyle(parsedCount > 0 ? MyMindTheme.secondaryText : MyMindTheme.mutedText)

                    Spacer()

                    Button("Cancel", action: onCancel)
                        .buttonStyle(SecondaryActionButtonStyle())

                    Button(parsedCount > 0 ? "Add \(parsedCount)" : "Add Entries") {
                        submitImport()
                    }
                    .buttonStyle(PrimaryActionButtonStyle(isDisabled: parsedCount == 0))
                    .disabled(parsedCount == 0)
                    .keyboardShortcut(.return, modifiers: .command)
                }
            }
        }
        .onAppear {
            isEditorFocused = true
        }
    }

    private func submitImport() {
        guard !didSubmit, parsedCount > 0 else { return }
        didSubmit = true
        if !onImport(rawText, mode, categoryId) {
            didSubmit = false
        }
    }

    private func modeOptionRow(_ targetMode: BulkPasteMode, title: String) -> some View {
        let isSelected = mode == targetMode
        return Button {
            mode = targetMode
        } label: {
            HStack(spacing: 8) {
                Image(systemName: isSelected ? "largecircle.fill.circle" : "circle")
                    .font(.system(size: 12))
                    .foregroundStyle(isSelected ? MyMindTheme.accent : MyMindTheme.mutedText)

                Text(title)
                    .font(.system(size: 12))
                    .foregroundStyle(isSelected ? MyMindTheme.primaryText : MyMindTheme.secondaryText)
                    .lineLimit(1)

                Spacer()
            }
            .padding(.horizontal, 9)
            .padding(.vertical, 6)
            .background(
                isSelected ? MyMindTheme.elevatedBackground : MyMindTheme.popoverBackground.opacity(0.5),
                in: RoundedRectangle(cornerRadius: 7, style: .continuous)
            )
            .overlay(
                RoundedRectangle(cornerRadius: 7, style: .continuous)
                    .stroke(isSelected ? MyMindTheme.accent.opacity(0.45) : MyMindTheme.borderSubtle, lineWidth: 1)
            )
        }
        .buttonStyle(.plain)
    }
}

private struct EditEntryModalView: View {
    let entry: Entry
    let categories: [MyMindCore.Category]
    let onCancel: () -> Void
    let onSave: (String, String) -> Bool

    @State private var text: String
    @State private var categoryId: String
    @State private var didSubmit = false
    @FocusState private var isEditorFocused: Bool

    init(
        entry: Entry,
        categories: [MyMindCore.Category],
        initialCategoryId: String,
        onCancel: @escaping () -> Void,
        onSave: @escaping (String, String) -> Bool
    ) {
        self.entry = entry
        self.categories = categories
        self.onCancel = onCancel
        self.onSave = onSave
        _text = State(initialValue: entry.text)
        _categoryId = State(initialValue: initialCategoryId)
    }

    private var canSave: Bool {
        !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    var body: some View {
        ModalCardContainer(title: "Edit Entry", onCancel: onCancel) {
            VStack(alignment: .leading, spacing: 10) {
                HStack(spacing: 8) {
                    Text("Category")
                        .font(.system(size: 11, weight: .medium))
                        .foregroundStyle(MyMindTheme.secondaryText)
                    CategoryMenuPicker(categories: categories, selection: $categoryId, maxWidth: 210)
                    Spacer()
                }

                TextEditor(text: $text)
                    .font(.system(size: 13))
                    .foregroundStyle(MyMindTheme.primaryText)
                    .scrollContentBackground(.hidden)
                    .focused($isEditorFocused)
                    .frame(height: 155)
                    .onKeyPress(keys: [.return], phases: .down) { press in
                        if press.modifiers.contains(.command), canSave {
                            submitSave()
                            return .handled
                        }
                        return .ignored
                    }
                    .padding(8)
                    .background(MyMindTheme.elevatedBackground, in: RoundedRectangle(cornerRadius: 8, style: .continuous))
                    .overlay(
                        RoundedRectangle(cornerRadius: 8, style: .continuous)
                            .stroke(isEditorFocused ? MyMindTheme.accent.opacity(0.55) : MyMindTheme.borderSubtle, lineWidth: 1)
                    )

                HStack {
                    Spacer()
                    Button("Cancel", action: onCancel)
                        .buttonStyle(SecondaryActionButtonStyle())
                    Button("Save") {
                        submitSave()
                    }
                    .buttonStyle(PrimaryActionButtonStyle(isDisabled: !canSave))
                    .disabled(!canSave)
                    .keyboardShortcut(.return, modifiers: .command)
                }
            }
        }
        .onAppear {
            isEditorFocused = true
        }
    }

    private func submitSave() {
        guard !didSubmit, canSave else { return }
        didSubmit = true
        if !onSave(text, categoryId) {
            didSubmit = false
        }
    }
}

private struct CategoryNameModalView: View {
    let title: String
    let actionTitle: String
    let onCancel: () -> Void
    let onConfirm: (String) -> Bool

    @State private var name: String
    @State private var didSubmit = false
    @FocusState private var isFieldFocused: Bool

    init(
        title: String,
        actionTitle: String,
        initialName: String,
        onCancel: @escaping () -> Void,
        onConfirm: @escaping (String) -> Bool
    ) {
        self.title = title
        self.actionTitle = actionTitle
        self.onCancel = onCancel
        self.onConfirm = onConfirm
        _name = State(initialValue: initialName)
    }

    private var canSubmit: Bool {
        !name.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    var body: some View {
        ModalCardContainer(title: title, onCancel: onCancel) {
            VStack(alignment: .leading, spacing: 12) {
                TextField("Category name", text: $name)
                    .textFieldStyle(.plain)
                    .font(.system(size: 13))
                    .foregroundStyle(MyMindTheme.primaryText)
                    .focused($isFieldFocused)
                    .padding(.horizontal, 10)
                    .padding(.vertical, 8)
                    .background(MyMindTheme.elevatedBackground, in: RoundedRectangle(cornerRadius: 8, style: .continuous))
                    .overlay(
                        RoundedRectangle(cornerRadius: 8, style: .continuous)
                            .stroke(isFieldFocused ? MyMindTheme.accent.opacity(0.55) : MyMindTheme.borderSubtle, lineWidth: 1)
                    )

                HStack {
                    Spacer()
                    Button("Cancel", action: onCancel)
                        .buttonStyle(SecondaryActionButtonStyle())
                    Button(actionTitle) {
                        submit()
                    }
                    .buttonStyle(PrimaryActionButtonStyle(isDisabled: !canSubmit))
                    .disabled(!canSubmit)
                    .keyboardShortcut(.defaultAction)
                }
            }
        }
        .onAppear {
            isFieldFocused = true
        }
    }

    private func submit() {
        guard !didSubmit, canSubmit else { return }
        didSubmit = true
        if !onConfirm(name) {
            didSubmit = false
        }
    }
}

private struct DeleteCategoryModalView: View {
    let category: MyMindCore.Category
    let onCancel: () -> Void
    let onConfirmDelete: () -> Void

    var body: some View {
        ModalCardContainer(title: "Delete Category?", onCancel: onCancel) {
            VStack(alignment: .leading, spacing: 12) {
                Text("Delete \"\(category.name)\"? Its entries will move to Sentences.")
                    .font(.system(size: 13))
                    .foregroundStyle(MyMindTheme.secondaryText)
                    .fixedSize(horizontal: false, vertical: true)

                HStack {
                    Spacer()
                    Button("Cancel", action: onCancel)
                        .buttonStyle(SecondaryActionButtonStyle())
                    Button("Delete Category", action: onConfirmDelete)
                        .buttonStyle(.plain)
                        .font(.system(size: 12, weight: .semibold))
                        .foregroundStyle(Color.white)
                        .padding(.horizontal, 12)
                        .padding(.vertical, 6)
                        .background(MyMindTheme.danger, in: RoundedRectangle(cornerRadius: 7, style: .continuous))
                }
            }
        }
    }
}

private struct PopoverWindowVisibilityObserver: NSViewRepresentable {
    let onVisibilityChanged: (Bool) -> Void

    func makeNSView(context: Context) -> WindowObserverNSView {
        let view = WindowObserverNSView()
        view.onVisibilityChanged = onVisibilityChanged
        return view
    }

    func updateNSView(_ nsView: WindowObserverNSView, context: Context) {
        nsView.onVisibilityChanged = onVisibilityChanged
    }

    static func dismantleNSView(_ nsView: WindowObserverNSView, coordinator: ()) {
        nsView.stopObserving()
    }
}

@MainActor
private final class WindowObserverNSView: NSView {
    var onVisibilityChanged: ((Bool) -> Void)?
    private var visibilityObservation: NSKeyValueObservation?
    private var lastObservedVisibility: Bool?

    override func viewDidMoveToWindow() {
        super.viewDidMoveToWindow()
        stopObserving()

        guard let window else {
            if lastObservedVisibility == true {
                lastObservedVisibility = false
                onVisibilityChanged?(false)
            }
            return
        }

        visibilityObservation = window.observe(\.isVisible, options: [.initial, .new]) { [weak self] _, change in
            let fallbackVisibility = change.newValue
            Self.runOnMainActor {
                guard let self else { return }
                let currentVisibility = self.window?.isVisible ?? fallbackVisibility ?? false
                self.handleVisibilityChange(currentVisibility)
            }
        }
    }

    func stopObserving() {
        visibilityObservation?.invalidate()
        visibilityObservation = nil
    }

    private func handleVisibilityChange(_ isVisible: Bool) {
        let previous = lastObservedVisibility
        guard previous != isVisible else {
            return
        }
        lastObservedVisibility = isVisible

        if isVisible {
            if let window, window.canBecomeKey, !window.isKeyWindow {
                window.makeKey()
            }
            onVisibilityChanged?(true)
        } else if previous == true {
            onVisibilityChanged?(false)
        }
    }

    private nonisolated static func runOnMainActor(_ work: @escaping @MainActor () -> Void) {
        if Thread.isMainThread {
            MainActor.assumeIsolated {
                work()
            }
        } else {
            Task { @MainActor in
                work()
            }
        }
    }
}

import TVServices

/// Le bandeau du haut de l'écran d'accueil quand JellyGames est dans le dock :
/// la partie en cours, puis les derniers jeux lancés. Choisir un jeu ouvre sa page dans l'app,
/// le bouton Lecture le lance directement.
final class ContentProvider: TVTopShelfContentProvider {
    override func loadTopShelfContent(completionHandler: @escaping (TVTopShelfContent?) -> Void) {
        let entries = TopShelfStore.load()
        TopShelfStore.markRead(count: entries.count)
        guard !entries.isEmpty else { return completionHandler(nil) }   // image fixe

        let style = TopShelfStore.style
        if style == "carousel" || style == "composite" {
            return completionHandler(carousel(entries, composite: style == "composite"))
        }

        func item(_ e: TopShelfStore.Entry) -> TVTopShelfSectionedItem {
            let item = TVTopShelfSectionedItem(identifier: e.id)
            item.title = e.running ? "\(e.name) · En cours" : e.name
            item.imageShape = .poster          // jaquettes (portrait)
            if let s = e.image, let u = URL(string: s) {
                item.setImageURL(u, for: .screenScale1x)
                item.setImageURL(u, for: .screenScale2x)
            }
            if let open = URL(string: "\(TopShelfStore.scheme)://game/\(e.id)") {
                item.displayAction = TVTopShelfAction(url: open)
            }
            if let play = URL(string: "\(TopShelfStore.scheme)://play/\(e.id)") {
                item.playAction = TVTopShelfAction(url: play)
            }
            return item
        }

        // les derniers jeux lancés d'abord, puis d'autres jeux de la bibliothèque
        var sections: [TVTopShelfItemCollection<TVTopShelfSectionedItem>] = []
        let recent = entries.filter { $0.recent || $0.running }
        let others = entries.filter { !($0.recent || $0.running) }
        if !recent.isEmpty {
            let s = TVTopShelfItemCollection(items: recent.map(item))
            s.title = "Derniers jeux"
            sections.append(s)
        }
        if !others.isEmpty {
            let s = TVTopShelfItemCollection(items: others.map(item))
            s.title = recent.isEmpty ? "Jeux" : "Autres jeux"
            sections.append(s)
        }
        completionHandler(TVTopShelfSectionedContent(sections: sections))
    }

    /// Style carrousel : en remontant dans le bandeau, tout l'écran prend l'image du jeu
    /// sélectionné, avec les boutons Jouer et Plus d'infos.
    private func carousel(_ entries: [TopShelfStore.Entry], composite: Bool) -> TVTopShelfContent {
        let items: [TVTopShelfCarouselItem] = entries.prefix(12).map { e in
            let item = TVTopShelfCarouselItem(identifier: e.id)
            item.title = e.name
            item.contextTitle = e.running ? "En cours" : (e.recent ? "Derniers jeux" : "JellyGames")
            // « Grand fond + jaquette » : l'image dessinée par l'app (fichier du groupe d'apps)
            let src = composite ? (e.composite ?? e.background ?? e.image) : (e.background ?? e.image)
            if let s = src, let u = URL(string: s) {
                item.setImageURL(u, for: .screenScale1x)
                item.setImageURL(u, for: .screenScale2x)
            }
            if let open = URL(string: "\(TopShelfStore.scheme)://game/\(e.id)") {
                item.displayAction = TVTopShelfAction(url: open)
            }
            if let play = URL(string: "\(TopShelfStore.scheme)://play/\(e.id)") {
                item.playAction = TVTopShelfAction(url: play)
            }
            return item
        }
        return TVTopShelfCarouselContent(style: .actions, items: items)
    }
}

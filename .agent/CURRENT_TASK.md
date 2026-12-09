# Current Task

- **Issue:** [#284](https://github.com/garanj/drytoast/issues/284) (`Site technical SEO, sitemap/robots, JSON-LD, and evergreen guides`)
- **Branch:** `feat/284-site-seo-and-guides`
- **Status:** Ready for Review

## Checklist
- [x] Add `site/robots.txt` and `site/sitemap.xml` covering all public canonical URLs (excluding `noindex` `/console` routes).
- [x] Add `SoftwareApplication` JSON-LD and subtle Obtainium link to `site/index.html`.
- [x] Add `Guides` navigation link across top-level `site/` pages, canonical tag on `site/privacy-policy.html`, and cross-links from `/configuration` and `/hardened`.
- [x] Publish `/guides` index (`site/guides/index.html`) and two evergreen guides:
  - `site/guides/diy-nfc-app-blocker.html`
  - `site/guides/block-apps-without-accessibility.html`
- [x] Verify HTML/XML validity, JSON-LD, internal links, and Gradle static checks (`spotlessCheck verifyArchitectureGuardrails`).
- [ ] Commit, push, and open PR (`Closes #284`) assigned to `garanj`.

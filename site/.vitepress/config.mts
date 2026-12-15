import { existsSync, statSync } from "node:fs";
import path from "node:path";
import { fileURLToPath } from "node:url";
import type MarkdownIt from "markdown-it";
import footnote from "markdown-it-footnote";
import type { Plugin } from "vite";
import { defineConfig } from "vitepress";
import llmstxt from "vitepress-plugin-llms";

const repository = "https://github.com/scalar-labs/scalardb-analytics-labs";
// The site reads the repository's Markdown where it is, so page URLs follow
// repository paths and the documents' relative links resolve unchanged.
const root = fileURLToPath(new URL("../..", import.meta.url));

/**
 * Points a relative link to a file that is not a page, such as a source file
 * or a directory, at that file on GitHub instead of a missing page.
 */
function linkNonPagesToGitHub(md: MarkdownIt): void {
	md.core.ruler.push("link-non-pages-to-github", (state) => {
		const source: unknown = state.env.realPath ?? state.env.path;
		if (typeof source !== "string") return;
		for (const block of state.tokens) {
			for (const token of block.children ?? []) {
				if (token.type !== "link_open") continue;
				const href = token.attrGet("href");
				if (href === null || href.startsWith("#") || /^[a-z][a-z0-9+.-]*:/i.test(href)) continue;
				const [target, hash] = href.split("#", 2);
				if (target === "" || target.endsWith(".md")) continue;
				const resolved = path.resolve(path.dirname(source), target);
				if (!existsSync(resolved)) continue;
				const kind = statSync(resolved).isDirectory() ? "tree" : "blob";
				const relative = path.relative(root, resolved).split(path.sep).join("/");
				token.attrSet("href", `${repository}/${kind}/main/${relative}${hash === undefined ? "" : `#${hash}`}`);
			}
		}
	});
}

const site = fileURLToPath(new URL("..", import.meta.url));

/**
 * Resolves the packages that compiled pages import from the site's
 * dependencies: pages outside `site/`, such as the READMEs, have no
 * `node_modules` above them.
 */
const resolveFromSite: Plugin = {
	name: "resolve-from-site",
	enforce: "pre",
	async resolveId(source, importer, options) {
		if (importer === undefined || importer.startsWith(site) || source.startsWith(".") || path.isAbsolute(source)) {
			return null;
		}
		if (!importer.startsWith(root) || path.extname(importer.split("?", 1)[0]) !== ".md") return null;
		return this.resolve(source, path.join(site, "index.md"), { ...options, skipSelf: true });
	},
};

export default defineConfig({
	title: "ScalarDB Analytics Labs",
	description: "A command-line application that queries data sources with SQL and builds a Semantic Catalog for a Query Agent.",
	lang: "en-US",
	base: "/scalardb-analytics-labs/",
	srcDir: "..",
	// Agent instructions, sources, build output, the upstream submodule, and
	// local worktrees are not documentation.
	srcExclude: ["AGENTS.md", "upstream/**", "**/build/**", "**/src/**", "**/node_modules/**", ".wtm/**"],
	// Explicit entries: vitepress-plugin-llms drops the slashes of a wildcard
	// parameter when it resolves a rewrite.
	rewrites: {
		"site/index.md": "index.md",
		"site/guide/getting-started.md": "guide/getting-started.md",
	},
	cleanUrls: true,
	lastUpdated: true,
	markdown: {
		config(md) {
			md.use(footnote);
			linkNonPagesToGitHub(md);
		},
	},
	vite: {
		plugins: [resolveFromSite, llmstxt({ domain: "https://scalar-labs.github.io" })],
		// Gradle build directories hold far more files than the site reads.
		server: { watch: { ignored: [`${root}**/build/**`, `${root}upstream/**`] } },
	},
	themeConfig: {
		nav: [
			{ text: "Guide", link: "/guide/getting-started" },
			{ text: "Developer", link: "/docs/README" },
			{ text: "Changelog", link: "/CHANGELOG" },
		],
		sidebar: [
			{
				text: "Guide",
				items: [
					{ text: "Getting started", link: "/guide/getting-started" },
					{ text: "Quickstart runbook", link: "/examples/quickstart/README" },
					{ text: "Agent-loop runbook", link: "/examples/agent-loop/README" },
					{ text: "CLI", link: "/application/README#standalone-cli" },
				],
			},
			{
				text: "Developer",
				collapsed: true,
				items: [
					{ text: "Developer documentation", link: "/docs/README" },
					{ text: "Repository", link: "/README" },
					{ text: "Development", link: "/DEVELOPMENT" },
					{ text: "Architecture", link: "/docs/architecture" },
					{ text: "Application", link: "/docs/application" },
					{ text: "Physical Catalog", link: "/docs/physical-catalog" },
					{ text: "Query Engine", link: "/docs/query-engine" },
					{ text: "Glossary", link: "/docs/glossary" },
					{ text: "Issue workflow", link: "/docs/issue-workflow" },
				],
			},
			// Top-level groups rather than ones nested in Developer:
			// vitepress-plugin-llms drops the base from nested groups' links.
			{
				text: "Semantic Catalog",
				collapsed: true,
				items: [
					{ text: "Overview", link: "/docs/semantic-catalog" },
					{ text: "Record model", link: "/docs/semantic-catalog/record-model" },
					{ text: "Catalog Snapshot", link: "/docs/semantic-catalog/catalog-snapshot" },
					{ text: "Construction", link: "/docs/semantic-catalog/construction" },
					{ text: "Generators", link: "/docs/semantic-catalog/generators" },
					{ text: "Public API", link: "/docs/semantic-catalog/public-api" },
					{ text: "Storage", link: "/docs/semantic-catalog/storage" },
					{ text: "Languages", link: "/docs/semantic-catalog/languages" },
					{ text: "Glossary", link: "/docs/semantic-catalog/glossary" },
				],
			},
			{
				text: "Modules",
				collapsed: true,
				items: [
					{ text: "Application", link: "/application/README" },
					{ text: "Connector", link: "/connector/README" },
					{ text: "DuckDB integration", link: "/duckdb/README" },
					{ text: "Physical Catalog", link: "/physical-catalog/README" },
				],
			},
			{
				text: "Design decisions",
				collapsed: true,
				items: [
					{ text: "How should DuckDB be packaged for the single-binary product experience?", link: "/docs/design/duckdb-distribution" },
					{ text: "Should Gradle orchestrate the polyglot repository build?", link: "/docs/design/gradle-build-orchestration" },
					{ text: "Where does the Physical Catalog run, and how does DuckDB reach it?", link: "/docs/design/physical-catalog-hosting" },
					{ text: "What identifies a table in the Physical Catalog?", link: "/docs/design/physical-catalog-resource-identifier" },
					{ text: "How does the build obtain the Physical Catalog?", link: "/docs/design/physical-catalog-source-boundary" },
					{ text: "How does the Physical Catalog persist Analytics types?", link: "/docs/design/physical-catalog-type-persistence" },
					{ text: "Which user policy does a new Semantic Catalog domain start with?", link: "/docs/design/semantic-catalog-default-user-policy" },
					{ text: "How are expression values in the Semantic Catalog represented?", link: "/docs/design/semantic-catalog-expression-values" },
					{ text: "What is the unit of a Semantic Catalog Generator?", link: "/docs/design/semantic-catalog-generator-granularity" },
					{ text: "How does machine judgement decide what deterministic signals do not settle?", link: "/docs/design/semantic-catalog-machine-judgement" },
					{ text: "When is a candidate whose premises are unconfirmed evaluated and presented?", link: "/docs/design/semantic-catalog-premise-review" },
					{ text: "Where does the Semantic Catalog store its records?", link: "/docs/design/semantic-catalog-store" },
					{ text: "How are Semantic Catalog URNs formed?", link: "/docs/design/semantic-catalog-urn-form" },
					{ text: "How are writes to one Semantic Catalog domain kept serializable?", link: "/docs/design/semantic-catalog-write-serialization" },
					{ text: "Why do both catalogs receive table metadata from one retrieval?", link: "/docs/design/shared-table-metadata-retrieval" },
				],
			},
			{ text: "Changelog", link: "/CHANGELOG" },
		],
		outline: [2, 3],
		search: { provider: "local" },
		editLink: { pattern: `${repository}/edit/main/:path` },
		socialLinks: [{ icon: "github", link: repository }],
	},
});

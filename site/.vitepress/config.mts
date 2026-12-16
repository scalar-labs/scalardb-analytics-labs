import footnote from "markdown-it-footnote";
import { defineConfig } from "vitepress";
import llmstxt from "vitepress-plugin-llms";
import { withMermaid } from "vitepress-plugin-mermaid";

const repository = "https://github.com/scalar-labs/scalardb-analytics-labs";

// The site's pages are written for the site under site/. The repository's
// Markdown, such as docs/, stays the canonical reference and is linked on
// GitHub rather than published here.
export default withMermaid(
	defineConfig({
		title: "ScalarDB Analytics Labs",
		description: "Let AI agents answer questions across your data sources, correctly.",
		lang: "en-US",
		base: "/scalardb-analytics-labs/",
		cleanUrls: true,
		lastUpdated: true,
		markdown: {
			config(md) {
				md.use(footnote);
			},
		},
		vite: {
			plugins: [llmstxt({ domain: "https://scalar-labs.github.io" })],
			// The dev server serves dependencies as ES modules. Pre-bundle Mermaid so
			// that its CommonJS dependencies, such as dayjs, load in the browser.
			optimizeDeps: { include: ["mermaid"] },
		},
		themeConfig: {
			nav: [
				{ text: "Guide", link: "/guide/getting-started" },
				{ text: "Reference", link: "/reference/cli" },
				{ text: "Architecture", link: "/architecture/" },
				{ text: "Changelog", link: "/changelog" },
			],
			sidebar: [
				{
					text: "Guide",
					items: [
						{ text: "Getting started", link: "/guide/getting-started" },
						{ text: "Concepts", link: "/guide/concepts" },
						{ text: "Using your own data", link: "/guide/your-own-data" },
					],
				},
				{
					text: "Tutorials",
					items: [
						{ text: "Query across sources", link: "/tutorials/cross-source-query" },
						{ text: "Answer with the Semantic Catalog", link: "/tutorials/agent-loop" },
					],
				},
				{
					text: "Reference",
					items: [{ text: "CLI", link: "/reference/cli" }],
				},
				{
					text: "Architecture",
					items: [
						{ text: "Overview", link: "/architecture/" },
						{ text: "Application", link: "/architecture/application" },
						{ text: "Physical Catalog", link: "/architecture/physical-catalog" },
						{ text: "Query Engine", link: "/architecture/query-engine" },
						{ text: "Semantic Catalog", link: "/architecture/semantic-catalog" },
					],
				},
				{ text: "Changelog", link: "/changelog" },
			],
			outline: [2, 3],
			search: { provider: "local" },
			editLink: { pattern: `${repository}/edit/main/site/:path` },
			socialLinks: [{ icon: "github", link: repository }],
		},
	}),
);

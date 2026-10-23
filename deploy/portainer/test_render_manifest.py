import unittest
from pathlib import Path
from render_manifest import render

class ManifestTests(unittest.TestCase):
    def test_same_release_and_runtime_secrets_are_preserved(self):
        source = Path(__file__).with_name('docker-compose.yml').read_text(encoding='utf-8')
        rendered = render(source, 'mb8019/devops', 'a' * 40)
        self.assertEqual(rendered.count(':sha-' + 'a' * 40), 2)
        self.assertIn('${POSTGRES_PASSWORD:?Set POSTGRES_PASSWORD in Portainer}', rendered)
        self.assertIn('${ANTHROPIC_API_KEY:-}', rendered)
        self.assertIn('name: warpluck_db-data', rendered)
        self.assertNotIn('build:', rendered)
    def test_rejects_untrusted_revision_or_repository(self):
        for repository, revision in [('mb8019/devops', 'main'), ('../../other', 'a' * 40), ('mb8019/devops', 'a' * 40 + '\n')]:
            with self.subTest(repository=repository, revision=revision):
                with self.assertRaises(ValueError):
                    render('${WARPLUCK_IMAGE_TAG:-latest}' * 2, repository, revision)
    def test_rejects_missing_image_pair(self):
        with self.assertRaises(ValueError):
            render('${WARPLUCK_IMAGE_TAG:-latest}', 'mb8019/devops', 'a' * 40)

if __name__ == '__main__':
    unittest.main()
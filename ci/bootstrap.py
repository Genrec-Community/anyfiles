import re, pathlib
b = open('ci/craft-bundle.txt').read()
parts = re.split(r'^#####FILE (.+)\n', b, flags=re.M)
for i in range(1, len(parts), 2):
    p = pathlib.Path(parts[i].strip())
    p.parent.mkdir(parents=True, exist_ok=True)
    p.write_text(parts[i + 1])

def sub(path, old, new):
    t = open(path).read()
    assert old in t, (path, old)
    open(path, 'w').write(t.replace(old, new, 1))

sub('app/build.gradle.kts', '  implementation(libs.androidx.navigation.compose)\n', '  implementation(libs.androidx.navigation.compose)\n  implementation(libs.androidx.webkit)\n')
sub('gradle/libs.versions.toml', '[versions]\n', '[versions]\nwebkit = "1.12.1"\n')
sub('gradle/libs.versions.toml', '[libraries]\n', '[libraries]\nandroidx-webkit = { group = "androidx.webkit", name = "webkit", version.ref = "webkit" }\n')
F = 'app/src/main/java/com/example/FolioApp.kt'
sub(F, 'import androidx.compose.runtime.getValue\n', 'import androidx.compose.runtime.getValue\nimport androidx.compose.runtime.setValue\nimport androidx.compose.runtime.mutableStateOf\nimport androidx.compose.runtime.saveable.rememberSaveable\nimport com.example.craft.CraftEditorScreen\nimport com.example.craft.CraftEngine\n')
NEW = '''                            var useNativeEngine by rememberSaveable(docId) { mutableStateOf(false) }
                            val docMeta by repository.observeDocument(docId)
                                .collectAsStateWithLifecycle(initialValue = null)
                            val craftDoc = docMeta?.document
                            val craftEngine = craftDoc?.let { CraftEngine.forFormat(it.format) }

                            if (craftDoc == null) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(MaterialTheme.colorScheme.background)
                                )
                            } else if (craftEngine != null && !useNativeEngine) {
                                CraftEditorScreen(
                                    engine = craftEngine,
                                    document = craftDoc,
                                    repository = repository,
                                    onNavigateBack = { navController.popBackStack() },
                                    onEngineFailed = { useNativeEngine = true }
                                )
                            } else {
'''
A = '                            val editorViewModel: DocumentEditorViewModel = viewModel('
sub(F, A, NEW + A)
E = '                                viewModel = editorViewModel,\n                                onNavigateBack = { navController.popBackStack() }\n                            )\n'
sub(F, E, E + '                            }\n')

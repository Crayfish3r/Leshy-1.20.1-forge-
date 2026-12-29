#!/usr/bin/env python3
"""Run Minecraft-independent regression tests using a Java 17+ JDK."""
from pathlib import Path
import subprocess
import tempfile
import os

ROOT = Path(__file__).resolve().parents[1]
JAVA = ROOT / 'src/main/java/com/makar/leshy'
CLASSES = ('ai/CombatPolicy.java', 'ai/TraversalGeometry.java', 'ai/StabilityPolicy.java', 'ai/PursuitPolicy.java',
           'ai/SweptCollision.java',
           'ai/UtilityBrain.java', 'ai/ParanormalBudget.java', 'director/DirectorPolicy.java',
           'director/NightPhase.java', 'director/NightmarePolicy.java', 'director/PlayerState.java',
           'horror/CueKind.java', 'horror/CuePolicy.java', 'horror/ParanoiaPolicy.java',
           'resistance/ResistanceMeter.java', 'resistance/BeamGeometry.java')
TESTS = ('CombatSelfTest', 'TraversalSelfTest', 'ParanoiaSelfTest', 'NightmareSelfTest', 'StabilitySelfTest', 'PursuitSelfTest',
         'SweptCollisionSelfTest')

def java_tool(name):
    home = os.environ.get('JAVA_HOME')
    return str(Path(home) / 'bin' / (name + ('.exe' if os.name == 'nt' else ''))) if home else name

if __name__ == '__main__':
    with tempfile.TemporaryDirectory(prefix='leshy-logic-') as target:
        subprocess.run([java_tool('javac'), '--release', '17', '-encoding', 'UTF-8', '-d', target,
                        *[str(JAVA / p) for p in CLASSES], *[str(ROOT / 'tools' / (t + '.java')) for t in TESTS]], check=True)
        for test in TESTS:
            subprocess.run([java_tool('java'), '-cp', target, test], check=True)

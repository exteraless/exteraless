"""Check the Ask AI album prompt and multi-image message model without an Android runtime."""
import shutil
import subprocess
from pathlib import Path

import pytest

ROOT = Path(__file__).resolve().parents[1]
SOURCES = [
    ROOT / 'TMessagesProj/src/main/java/app/exteraless/ai/AlbumAi.java',
    ROOT / 'TMessagesProj/src/main/java/app/exteraless/ai/data/ImagePart.java',
    ROOT / 'TMessagesProj/src/main/java/app/exteraless/ai/data/Message.java',
    ROOT / 'tests/album_ai/AlbumAiTest.java',
]


@pytest.fixture(scope='module')
def classpath(tmp_path_factory):
    if not shutil.which('javac'):
        pytest.skip('JDK required')
    tmp = tmp_path_factory.mktemp('album_ai')
    subprocess.run(['javac', '-d', str(tmp), *[str(path) for path in SOURCES]],
                   check=True, capture_output=True, text=True)
    return str(tmp)


@pytest.mark.parametrize('scenario', [
    'single_photo_caption',
    'album_photos_captions',
    'album_without_captions',
    'mixed_album',
    'no_attached_photos',
    'message_images',
])
def test_album_prompt(classpath, scenario):
    subprocess.run(['java', '-cp', classpath, 'AlbumAiTest', scenario],
                   check=True, capture_output=True, text=True)


def test_client_encodes_all_message_images():
    source = (ROOT / 'TMessagesProj/src/main/java/app/exteraless/ai/network/Client.java').read_text()
    assert 'List<ImagePart> images = message.getImages();' in source
    assert 'for (int a = 0; a < images.size(); a++)' in source
    assert 'parts.put(new JSONObject().put("type", "image_url")' in source


def test_ai_sheet_loads_every_album_image():
    source = (ROOT / 'TMessagesProj/src/main/java/app/exteraless/ai/ui/AiResponseSheet.java').read_text()
    assert 'Client.loadImagePart(imagePaths.get(a))' in source
    assert 'new Message("user", prompt, images)' in source


def test_chat_activity_routes_albums_to_album_request():
    source = (ROOT / 'TMessagesProj/src/main/java/org/telegram/ui/ChatActivity.java').read_text()
    assert '&& canAskAiAbout(message))' in source
    assert 'new app.exteraless.ai.AlbumAiRequest(currentAccount, album,' in source
    assert 'showAskAi(prompt, imagePaths);' in source

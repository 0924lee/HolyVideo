import { describe, it, expect } from '@ohos/hypium';
import {
  ClipRecord,
  computeCatalogId,
  filterAndGroupClips,
  parseXCookie,
  parsePluginPage,
  resolveStreamUrl
} from '../main/ets/common/HvLogic';

export default function localUnitTest() {
  describe('HvLogicTest', () => {
    it('parse_x_cookie', 0, () => {
      const parsed = parseXCookie('auth_token=abc; ct0=def');
      expect(parsed.success).assertTrue();
      expect(parsed.authToken).assertEqual('abc');
      expect(parsed.ct0).assertEqual('def');
    });

    it('catalog_id_stable', 0, () => {
      expect(computeCatalogId('{"meta":{},"posts":[]}')).assertEqual('cat-a7d0a8f5eede978e');
    });

    it('filter_and_group', 0, () => {
      const clip: ClipRecord = {
        catalogId: 'cat-1',
        itemKey: '1',
        postId: '1',
        mediaKey: 'm1',
        account: 'Alice',
        postUrl: '',
        caption: 'Hello',
        createdAtShanghai: '2026-02-01 10:00:00',
        createdAtEpochMs: 0,
        possiblySensitive: false,
        mediaType: 'video',
        durationMs: 0,
        durationLabel: '0:10',
        width: 1280,
        height: 720,
        previewImageUrl: '',
        mp4Url: 'https://cdn.example/a.mp4',
        bitRate: 0,
        sortIndex: 0,
        variantsJson: '[]'
      };
      const groups = filterAndGroupClips([clip], 'hello', 'all', 'account');
      expect(groups.length).assertEqual(1);
      expect(groups[0].title).assertEqual('@alice');
      expect(groups[0].items.length).assertEqual(1);
    });

    it('plugin_page_parse', 0, () => {
      const page = parsePluginPage({ items: [{ id: 'a', title: 'A' }], page: 2, hasNext: true }, 1);
      expect(page.items.length).assertEqual(1);
      expect(page.page).assertEqual(2);
      expect(page.hasNext).assertTrue();
    });

    it('pikpak_reference_url', 0, () => {
      const clip: ClipRecord = {
        catalogId: 'cat-1',
        itemKey: 'pk',
        postId: '',
        mediaKey: 'pp1.GCID.FILE-1.-.FOLDER-9',
        account: '',
        postUrl: '',
        caption: '',
        createdAtShanghai: '',
        createdAtEpochMs: 0,
        possiblySensitive: false,
        mediaType: 'pikpak',
        durationMs: 0,
        durationLabel: '',
        width: 0,
        height: 0,
        previewImageUrl: '',
        mp4Url: '',
        bitRate: 0,
        sortIndex: 0,
        variantsJson: '[]'
      };
      expect(resolveStreamUrl(clip)).assertEqual('holyvideo-pp://GCID/FILE-1/-');
    });
  });
}

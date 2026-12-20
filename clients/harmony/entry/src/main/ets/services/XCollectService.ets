// X 采集服务：x.collect 通过 core 异步任务执行并支持取消。
import {
  XCollectRequestModel,
  XCollectResult,
  XRawPost,
  XTimelinePage,
  XUserProfile
} from '../common/HvLogic';
import { HvCoreClient, TaskCancellation } from './HvCoreClient';

interface XCollectPayload {
  handle: string;
  userId: string;
  authToken: string;
  ct0: string;
  includeRetweets: boolean;
  skipReplies: boolean;
  keepForeignVideos: boolean;
  limit: number;
}

interface JsonPayload {
  json: string;
}

export class XCollectService {
  private client: HvCoreClient;

  constructor(client: HvCoreClient) {
    this.client = client;
  }

  async collect(
    request: XCollectRequestModel,
    cancellation?: TaskCancellation,
    onState?: (state: string) => void
  ): Promise<XCollectResult | null> {
    const payload: XCollectPayload = {
      handle: request.handle,
      userId: request.userId,
      authToken: request.authToken,
      ct0: request.ct0,
      includeRetweets: request.includeRetweets,
      skipReplies: request.skipReplies,
      keepForeignVideos: request.keepForeignVideos,
      limit: request.limit
    };
    return await this.client.executeTask<XCollectResult>('x.collect', payload, 250, cancellation, onState);
  }

  async parseUser(json: string): Promise<XUserProfile | null> {
    const payload: JsonPayload = { json: json };
    return await this.client.callValue<XUserProfile | null>('x.parse_user', payload);
  }

  async parseTimeline(json: string): Promise<XTimelinePage> {
    const payload: JsonPayload = { json: json };
    const value = await this.client.callValue<XTimelinePage>('x.parse_timeline', payload);
    if (value === null) {
      const empty: XTimelinePage = { posts: [] };
      return empty;
    }
    return value;
  }

  async parseTweet(json: string): Promise<XRawPost | null> {
    const payload: JsonPayload = { json: json };
    return await this.client.callValue<XRawPost | null>('x.parse_tweet', payload);
  }
}
